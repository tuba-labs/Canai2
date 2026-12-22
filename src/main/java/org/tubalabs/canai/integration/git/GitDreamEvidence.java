package org.tubalabs.canai.integration.git;

import static org.tubalabs.canai.integration.git.LocalGitCommand.run;

import java.io.BufferedInputStream;
import java.io.BufferedWriter;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.tools.CanaiDirectory;

@Component
final class GitDreamEvidence implements DreamEvidence {
  private static final String ARCHIVE = CanaiDirectory.NAME + "/tickets_done/";

  @Override
  public String head(Path board) {
    return run(board, "rev-parse", "--verify", "HEAD").require("Read board history");
  }

  @Override
  public List<String> archives(Path board, String base, String head) {
    if (!MergeRefs.validCommit(head) || !base.isEmpty() && !MergeRefs.validCommit(base)) {
      throw new IllegalArgumentException("Invalid board history revision.");
    }
    if (base.equals(head)) {
      return List.of();
    }
    final String names = base.isEmpty()
        ? run(board, "ls-tree", "-r", "--name-only", head, "--", ARCHIVE)
            .require("List completed tickets")
        : run(board, "diff", "--name-only", "--no-renames", "--diff-filter=AM", base, head,
            "--", ARCHIVE).require("Compare completed tickets");
    if (names.isEmpty()) {
      return List.of();
    }
    // A review's own archive must never generate the next review.
    final LocalGitCommand.Result dreams = run(board, "grep", "-l", "-E",
        "^type: [[:punct:]]?(DREAMING|CODE_HEALTH)[[:punct:]]?$", head, "--",
        ARCHIVE + "*/*/ticket.yml");
    if (dreams.exit() != 1) {
      dreams.require("Identify archived Dreaming tickets");
    }
    final Set<String> excluded = dreams.output().lines()
        .filter(line -> line.startsWith(head + ":"))
        .map(line -> line.substring(head.length() + 1, line.lastIndexOf('/')))
        .collect(Collectors.toSet());
    return names.lines().filter(path -> path.startsWith(ARCHIVE))
        .map(path -> path.substring(ARCHIVE.length()).split("/", 3))
        .filter(parts -> parts.length == 3 && parts[0].matches("[0-9]{4}-[0-9]{2}")
            && parts[1].matches("CA-[0-9]{6}-[A-Z2-9]{6}"))
        .map(parts -> ARCHIVE + parts[0] + "/" + parts[1])
        .filter(path -> !excluded.contains(path)).distinct().sorted().toList();
  }

  @Override
  public List<DreamFile> tree(Path source, String testing) {
    if (!MergeRefs.validCommit(testing)) {
      throw new IllegalArgumentException("Invalid testing revision.");
    }
    return files(LocalGitCommand.exact(source, "ls-tree", "-rlz", testing), DreamFile::eligible);
  }

  private List<DreamFile> files(String listing, Predicate<String> eligible) {
    final List<DreamFile> result = new ArrayList<>();
    for (final String line : listing.split("\0")) {
      if (!line.startsWith("100")) {
        continue;
      }
      final int separator = line.indexOf('\t');
      final String path = line.substring(separator + 1);
      final String[] fields = line.substring(0, separator).split(" +");
      if (eligible.test(path) && Long.parseLong(fields[3]) <= 1_048_576) {
        result.add(new DreamFile(path, fields[2]));
      }
    }
    return result;
  }

  @Override
  public void export(Path source, List<DreamFile> files, Path directory) throws IOException {
    // Numbered blobs cannot become executable project configuration or escape the snapshot.
    final Process process = LocalGitCommand.prepare(source,
        LocalGitCommand.git("cat-file", "--batch"))
        .redirectError(ProcessBuilder.Redirect.DISCARD).start();
    try (final DataInputStream input = new DataInputStream(
        new BufferedInputStream(process.getInputStream()));
         final BufferedWriter output = process.outputWriter()) {
      int index = 0;
      for (final DreamFile file : files) {
        if (!MergeRefs.validCommit(file.blob()) || !DreamFile.eligible(file.path())) {
          throw new IOException("Invalid Dreaming file.");
        }
        output.write(file.blob() + "\n");
        output.flush();
        final StringBuilder header = new StringBuilder();
        for (int ch = input.readUnsignedByte(); ch != '\n'; ch = input.readUnsignedByte()) {
          header.append((char) ch);
        }
        final String prefix = file.blob() + " blob ";
        if (!header.toString().startsWith(prefix)) {
          throw new IOException("Missing pinned file.");
        }
        final int length = Integer.parseInt(header.substring(prefix.length()));
        final byte[] bytes = input.readNBytes(length);
        if (bytes.length != length || input.readUnsignedByte() != '\n') {
          throw new IOException("Incomplete pinned file.");
        }
        Files.write(directory.resolve(++index + ".txt"), bytes);
      }
    } finally {
      process.destroy();
    }
  }

  @Override
  public void reference(Path source, String testing, Path directory) throws IOException {
    indexed(source, directory, tree(source, testing));
  }

  @Override
  public void feedback(Path board, String history, List<String> archives, Path directory)
      throws IOException {
    if (!MergeRefs.validCommit(history)) {
      throw new IllegalArgumentException("Invalid board history revision.");
    }
    final List<String> args = new ArrayList<>(List.of("ls-tree", "-rlz", history, "--"));
    args.addAll(archives);
    final String listing = LocalGitCommand.exact(board, args.toArray(String[]::new));
    final List<DreamFile> feedback = files(listing, path -> archives.stream()
        .anyMatch(folder -> path.startsWith(folder + "/")
            && path.substring(folder.length() + 1).matches(
                "ticket[.]yml|(description|design)[.]md|(comments|testableGoals|input)/.+/"
                    + "((metadata|goal)[.]yml|(body|description|testedGoalText|comment|question"
                    + "|answer)[.]md)")));
    indexed(board, directory, feedback.stream().map(file -> new DreamFile(
        file.path().substring(ARCHIVE.length()), file.blob())).toList());
  }

  private void indexed(Path source, Path directory, List<DreamFile> files) throws IOException {
    final StringBuilder index = new StringBuilder();
    int number = 0;
    for (final DreamFile file : files) {
      index.append(++number).append(".txt = ").append(file.path()).append('\n');
    }
    Files.writeString(directory.resolve("index.tsv"), index);
    export(source, files, directory);
  }

  @Override
  public boolean file(Path source, String testing, String path) {
    return MergeRefs.validCommit(testing) && DreamFile.eligible(path) && !path.contains(":")
        && !path.startsWith("/") && !path.contains("..") && !path.contains("\\")
        && !path.startsWith(CanaiDirectory.NAME + "/")
        && run(source, "cat-file", "-t", testing + ":" + path).output().equals("blob");
  }
}

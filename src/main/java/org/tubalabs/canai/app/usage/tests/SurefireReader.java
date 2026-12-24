package org.tubalabs.canai.app.usage.tests;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;
import org.tubalabs.canai.tools.RepositoryFiles;

/** Only fresh, completed Surefire XML in the bound workspace can supply case measurements. */
record SurefireReader(Path workspace, Instant start, Instant end) {
  private static final int MAX_FILE = 16 * 1024 * 1024;

  void collect(MeasuredCases cases) throws IOException {
    final RepositoryFiles files = new RepositoryFiles(workspace);
    final XMLInputFactory xml = XMLInputFactory.newDefaultFactory();
    xml.setProperty(XMLInputFactory.SUPPORT_DTD, false);
    xml.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false);
    long remaining = 256L * 1024 * 1024;
    for (final Path file : files.entries(workspace.resolve("target/surefire-reports"))) {
      final String name = file.getFileName().toString();
      if (!name.startsWith("TEST-") || !name.endsWith(".xml")) {
        continue;
      }
      final int before = cases.getValues().size();
      try {
        final BasicFileAttributes stamp = files.fileAttributes(file);
        final Instant modified = stamp.lastModifiedTime().toInstant();
        if (!modified.isAfter(start) || modified.isAfter(end)) {
          continue;
        }
        if (stamp.size() > MAX_FILE || stamp.size() > remaining) {
          cases.partial = true;
          continue;
        }
        remaining -= stamp.size();
        try (final InputStream input = files.input(file)) {
          final byte[] bytes = input.readNBytes((int) stamp.size() + 1);
          if (bytes.length != stamp.size()
              || !stamp.lastModifiedTime().equals(files.fileAttributes(file).lastModifiedTime())) {
            cases.partial = true;
            continue;
          }
          parse(xml.createXMLStreamReader(new ByteArrayInputStream(bytes)), cases);
        }
      } catch (final IOException | XMLStreamException invalid) {
        cases.getValues().subList(before, cases.getValues().size()).clear();
        cases.partial = true;
      }
    }
  }

  private static void parse(XMLStreamReader xml, MeasuredCases cases) throws XMLStreamException {
    try {
      String suite = null;
      String type = null;
      String method = null;
      String time = null;
      boolean skipped = false;
      int depth = 0;
      final int before = cases.getValues().size();
      while (xml.hasNext()) {
        final int event = xml.next();
        if (event == XMLStreamConstants.DTD) {
          throw new XMLStreamException("Unexpected DTD.");
        }
        if (event == XMLStreamConstants.START_ELEMENT) {
          depth++;
          if (depth == 1 && xml.getLocalName().equals("testsuite")) {
            suite = xml.getAttributeValue(null, "name");
          } else if (depth == 2 && xml.getLocalName().equals("testcase")) {
            type = xml.getAttributeValue(null, "classname");
            method = xml.getAttributeValue(null, "name");
            time = xml.getAttributeValue(null, "time");
            skipped = false;
          } else if (depth == 3 && xml.getLocalName().equals("skipped")) {
            skipped = true;
          }
        } else if (event == XMLStreamConstants.END_ELEMENT) {
          if (depth == 2 && xml.getLocalName().equals("testcase") && !skipped) {
            cases.add(suite, type, method, time);
          }
          depth--;
        }
      }
      cases.partial |= cases.getValues().size() == before;
    } finally {
      xml.close();
    }
  }
}

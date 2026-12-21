package org.tubalabs.canai.integration.notification.matrix.session;

import static java.nio.file.LinkOption.NOFOLLOW_LINKS;

import com.sun.security.auth.module.NTSystem;
import com.sun.security.auth.module.UnixSystem;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryFlag;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFilePermissions;
import java.nio.file.attribute.UserPrincipal;
import java.util.EnumSet;
import java.util.List;

/** Protect empty directories before writing data. Never silently repair existing permissions. */
final class MatrixProtection {
  private final boolean unix;
  private final long uid;
  private final UserPrincipal account;

  MatrixProtection(Path root) throws IOException {
    unix = root.getFileSystem().supportedFileAttributeViews().contains("unix");
    if (unix) {
      uid = new UnixSystem().getUid();
      account = null;
    } else {
      uid = -1;
      if (!Files.getFileStore(root).supportsFileAttributeView(AclFileAttributeView.class)) {
        throw new IOException("Unsupported Matrix filesystem.");
      }
      final NTSystem user = new NTSystem();
      account = root.getFileSystem().getUserPrincipalLookupService()
          .lookupPrincipalByName(user.getDomain() + "\\" + user.getName());
    }
  }

  void create(Path directory) throws IOException {
    if (unix) {
      Files.createDirectory(directory,
          PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
    } else {
      Files.createDirectory(directory);
      final AclEntry grant = AclEntry.newBuilder().setType(AclEntryType.ALLOW)
          .setPrincipal(account).setPermissions(EnumSet.allOf(AclEntryPermission.class))
          .setFlags(AclEntryFlag.DIRECTORY_INHERIT, AclEntryFlag.FILE_INHERIT).build();
      acl(directory).setAcl(List.of(grant));
    }
    check(directory, true);
  }

  void checkParent(Path path) throws IOException {
    if (unix) {
      final int mode = (int) Files.getAttribute(path, "unix:mode", NOFOLLOW_LINKS);
      final int owner = (int) Files.getAttribute(path, "unix:uid", NOFOLLOW_LINKS);
      if (owner != uid || (mode & 0022) != 0) {
        throw new IOException("Unsafe Matrix parent directory.");
      }
    } else if (!allowed(acl(path).getOwner())) {
      throw new IOException("Unsafe Matrix parent directory owner.");
    }
  }

  void check(Path path, boolean directory) throws IOException {
    if (unix) {
      final int mode = (int) Files.getAttribute(path, "unix:mode", NOFOLLOW_LINKS);
      final int owner = (int) Files.getAttribute(path, "unix:uid", NOFOLLOW_LINKS);
      if (owner != uid || (mode & 0777) != (directory ? 0700 : 0600)
          || !directory && (int) Files.getAttribute(path, "unix:nlink", NOFOLLOW_LINKS) != 1) {
        throw new IOException("Unsafe Matrix permissions.");
      }
    } else {
      final AclFileAttributeView view = acl(path);
      final List<AclEntry> grants = view.getAcl().stream()
          .filter(entry -> entry.type() == AclEntryType.ALLOW).toList();
      if (!allowed(view.getOwner()) || grants.isEmpty()
          || grants.stream().anyMatch(entry -> !allowed(entry.principal()))
          || directory && grants.stream().noneMatch(entry -> entry.principal().equals(account)
              && entry.flags().containsAll(List.of(AclEntryFlag.DIRECTORY_INHERIT,
                  AclEntryFlag.FILE_INHERIT)))) {
        throw new IOException("Unsafe Matrix ACL.");
      }
    }
  }

  private boolean allowed(UserPrincipal principal) {
    return account.equals(principal)
        || "NT AUTHORITY\\SYSTEM".equalsIgnoreCase(principal.getName())
        || "BUILTIN\\Administrators".equalsIgnoreCase(principal.getName());
  }

  private static AclFileAttributeView acl(Path path) {
    return Files.getFileAttributeView(path, AclFileAttributeView.class, NOFOLLOW_LINKS);
  }
}

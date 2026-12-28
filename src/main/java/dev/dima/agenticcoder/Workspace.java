package dev.dima.agenticcoder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;

final class Workspace {

    private final Path root;

    Workspace(Path root) throws IOException {
        this.root = root.toRealPath();
        if (!Files.isDirectory(this.root)) {
            throw new IOException("Workspace is not a directory: " + this.root);
        }
    }

    Path root() {
        return root;
    }

    Path existingFile(String relativePath) throws IOException {
        Path candidate = resolveRelative(relativePath);
        Path resolved = candidate.toRealPath();
        requireInsideWorkspace(resolved);
        if (!Files.isRegularFile(resolved)) {
            throw new IOException("Not a regular file: " + relativePath);
        }
        return resolved;
    }

    Path fileForWrite(String relativePath) throws IOException {
        Path candidate = resolveRelative(relativePath);
        Path parent = candidate.getParent();
        if (parent == null || !Files.isDirectory(parent)) {
            throw new IOException("Parent directory does not exist: " + relativePath);
        }
        requireInsideWorkspace(parent.toRealPath());
        if (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS)) {
            if (Files.isSymbolicLink(candidate)) {
                throw new IOException("Refusing to write through a symbolic link: " + relativePath);
            }
            if (!Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
                throw new IOException("Not a regular file: " + relativePath);
            }
        }
        return candidate;
    }

    private Path resolveRelative(String relativePath) throws IOException {
        if (relativePath == null || relativePath.isBlank()) {
            throw new IOException("Path must not be blank");
        }
        Path supplied = Path.of(relativePath);
        if (supplied.isAbsolute()) {
            throw new IOException("Absolute paths are not allowed");
        }
        Path candidate = root.resolve(supplied).normalize();
        requireInsideWorkspace(candidate);
        return candidate;
    }

    private void requireInsideWorkspace(Path path) throws IOException {
        if (!path.startsWith(root)) {
            throw new IOException("Path escapes the selected workspace");
        }
    }
}

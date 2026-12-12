package org.devio.takephoto.uitl;

import java.io.File;
import java.io.IOException;

/** File operations for the built-in compressor. Never use an input as an output. */
final class PhotoFiles {
    private PhotoFiles() {
    }

    static File createOutput(File cacheDir) throws IOException {
        if (cacheDir == null) {
            throw new IOException("Photo cache unavailable");
        }
        File dir = new File(cacheDir, "takephoto_cache");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new IOException("Cannot create photo cache");
        }
        // Reserve the name atomically, even for concurrent requests with identical file names.
        return File.createTempFile("photo-", ".jpg", dir);
    }

    static boolean removeAfterSuccess(File original, File output) {
        try {
            if (!original.isFile() || !output.isFile() || output.length() == 0
                || original.getCanonicalFile().equals(output.getCanonicalFile())) {
                return false;
            }
            return original.delete();
        } catch (IOException | SecurityException e) {
            return false;
        }
    }
}

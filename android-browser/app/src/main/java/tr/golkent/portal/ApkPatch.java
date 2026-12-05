package tr.golkent.portal;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.util.zip.GZIPInputStream;

final class ApkPatch {
    private static final int MAGIC = 0x43525031; // CRP1

    static void apply(File base, File patch, File output, long expectedSize) throws IOException {
        try (RandomAccessFile source = new RandomAccessFile(base, "r");
             DataInputStream recipe = new DataInputStream(new GZIPInputStream(
                 new BufferedInputStream(new FileInputStream(patch))));
             OutputStream target = new BufferedOutputStream(new FileOutputStream(output))) {
            if (recipe.readInt() != MAGIC || recipe.readInt() != expectedSize) {
                throw new IOException("Patch header mismatch");
            }
            byte[] buffer = new byte[32768];
            long written = 0;
            while (written < expectedSize) {
                int length = recipe.readInt();
                if (length == 0 || Math.abs((long) length) > expectedSize - written) {
                    throw new IOException("Invalid patch operation");
                }
                if (length > 0) {
                    long offset = recipe.readInt();
                    if (offset < 0 || offset + length > source.length()) {
                        throw new IOException("Invalid source range");
                    }
                    source.seek(offset);
                    copy(source, target, length, buffer);
                    written += length;
                } else {
                    copy(recipe, target, -length, buffer);
                    written -= length;
                }
            }
            if (recipe.read() != -1) throw new IOException("Trailing patch data");
        }
    }

    private static void copy(java.io.DataInput input, OutputStream output, int count, byte[] buffer)
            throws IOException {
        while (count > 0) {
            int block = Math.min(count, buffer.length);
            input.readFully(buffer, 0, block);
            output.write(buffer, 0, block);
            count -= block;
        }
    }
}

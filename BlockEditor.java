import java.io.IOException;
import java.nio.charset.StandardCharsets;

public class BlockEditor {
    private final FS fs;
    private final int blockNo;
    private final byte[] buffer;
    private final int blockSize;

    public BlockEditor(FS fs, int blockNo, byte[] buffer, int blockSize) {
        this.fs = fs;
        this.blockNo = blockNo;
        this.buffer = buffer;
        this.blockSize = blockSize;
    }

    // --- Helpers d’écriture ---

    public BlockEditor putByte(int offset, int value) {
        checkBounds(offset, 1);
        buffer[offset] = (byte) value;
        return this;
    }

    public BlockEditor putInt(int offset, int value) {
        checkBounds(offset, 4);
        buffer[offset]     = (byte) ((value >> 24) & 0xFF);
        buffer[offset + 1] = (byte) ((value >> 16) & 0xFF);
        buffer[offset + 2] = (byte) ((value >> 8)  & 0xFF);
        buffer[offset + 3] = (byte) ( value        & 0xFF);
        return this;
    }

    public BlockEditor putLong(int offset, long value) {
        checkBounds(offset, 8);
        buffer[offset]     = (byte) ((value >> 56) & 0xFF);
        buffer[offset + 1] = (byte) ((value >> 48) & 0xFF);
        buffer[offset + 2] = (byte) ((value >> 40) & 0xFF);
        buffer[offset + 3] = (byte) ((value >> 32) & 0xFF);
        buffer[offset + 4] = (byte) ((value >> 24) & 0xFF);
        buffer[offset + 5] = (byte) ((value >> 16) & 0xFF);
        buffer[offset + 6] = (byte) ((value >> 8)  & 0xFF);
        buffer[offset + 7] = (byte) ( value        & 0xFF);
        return this;
    }

    /** Écrit une chaîne ASCII sur une longueur fixe (tronque/pad en 0x00). */
    public BlockEditor putAscii(int offset, String s, int len) {
        checkBounds(offset, len);
        byte[] src = s == null ? new byte[0] : s.getBytes(StandardCharsets.US_ASCII);
        int n = Math.min(len, src.length);
        System.arraycopy(src, 0, buffer, offset, n);
        // padding 0x00
        for (int i = n; i < len; i++) buffer[offset + i] = 0;
        return this;
    }

    /** Copie brute de bytes (tronque si len dépasse). */
    public BlockEditor putBytes(int offset, byte[] src, int len) {
        if (src == null) return this;
        int n = Math.min(len, src.length);
        checkBounds(offset, n);
        System.arraycopy(src, 0, buffer, offset, n);
        return this;
    }

    public BlockEditor putBytes(int offset, byte[] src, int srcOffset, int len) {
        if (src == null) return this;
        int n = Math.min(len, src.length - srcOffset);
        checkBounds(offset, n);
        System.arraycopy(src, srcOffset, buffer, offset, n);
        return this;
    }


    /** Remplit de value (ex: 0) une zone du bloc. */
    public BlockEditor fill(int offset, int len, int value) {
        checkBounds(offset, len);
        byte b = (byte) value;
        for (int i = 0; i < len; i++) buffer[offset + i] = b;
        return this;
    }

    // --- Helpers de lecture ---

    public byte getByte(int offset) {
        checkBounds(offset, 1);
        return buffer[offset];
    }

    public int getInt(int offset) {
        checkBounds(offset, 4);
        return ((buffer[offset]   & 0xFF) << 24)
            | ((buffer[offset+1] & 0xFF) << 16)
            | ((buffer[offset+2] & 0xFF) << 8)
            |  (buffer[offset+3] & 0xFF);
    }

    public long getLong(int offset) {
        checkBounds(offset, 8);
        return ((long)(buffer[offset]   & 0xFF) << 56)
            | ((long)(buffer[offset+1] & 0xFF) << 48)
            | ((long)(buffer[offset+2] & 0xFF) << 40)
            | ((long)(buffer[offset+3] & 0xFF) << 32)
            | ((long)(buffer[offset+4] & 0xFF) << 24)
            | ((long)(buffer[offset+5] & 0xFF) << 16)
            | ((long)(buffer[offset+6] & 0xFF) << 8)
            |  (long)(buffer[offset+7] & 0xFF);
    }

    public String getAscii(int offset, int len) {
        checkBounds(offset, len);
        int end = offset + len;
        // tronque à la première occurrence de 0x00 (padding)
        int realEnd = offset;
        while (realEnd < end && buffer[realEnd] != 0) realEnd++;
        return new String(buffer, offset, realEnd - offset, StandardCharsets.US_ASCII);
    }

    public byte[] getBytes(int offset, int len) {
        checkBounds(offset, len);
        byte[] out = new byte[len];
        System.arraycopy(buffer, offset, out, 0, len);
        return out;
    }


    // --- Commit / accès ---

    public void commit() throws IOException {
        fs.writeBlock(blockNo, buffer);
    }

    public int blockNo() { return blockNo; }
    public byte[] buffer() { return buffer; }

    // --- Sécurité ---

    private void checkBounds(int offset, int len) {
        if (offset < 0 || len < 0 || offset + len > blockSize) {
            throw new IndexOutOfBoundsException("Write out of block bounds: off=" + offset + " len=" + len);
        }
    }
}

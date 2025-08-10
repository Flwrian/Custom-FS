import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

public class FS {
    private final int blockSize = 4096; // 4 Ko
    private final int numBlocks;        // nombre total de blocs
    private final long totalSizeBytes;  // taille totale du FS en octets

    private SuperBloc sb;

    private File diskFile;
    RandomAccessFile raf;

    // Offsets
    static final int SB_OFF_MAGIC             = 0x00; // 4
    static final int SB_OFF_VERSION           = 0x04; // 4
    static final int SB_OFF_BLOCK_SIZE        = 0x08; // 4
    static final int SB_OFF_NUM_BLOCKS        = 0x0C; // 4
    static final int SB_OFF_INODE_COUNT       = 0x10; // 4
    static final int SB_OFF_INODE_TBL_BLOCKS  = 0x14; // 4
    static final int SB_OFF_INODE_TBL_START   = 0x18; // 4
    static final int SB_OFF_INODE_BMAP_START  = 0x1C; // 4
    static final int SB_OFF_INODE_BMAP_BLOCKS = 0x20; // 4
    static final int SB_OFF_DATA_BMAP_START   = 0x24; // 4
    static final int SB_OFF_DATA_BMAP_BLOCKS  = 0x28; // 4
    static final int SB_OFF_DATA_START        = 0x2C; // 4
    static final int SUPERBLOCK_BYTES         = 0x30; // 48 bytes


    /**
     * @param sizeBytes taille du disque virtuel en octets
     */
    public FS(long sizeBytes, String path) {
        this.totalSizeBytes = sizeBytes;
        this.numBlocks = (int) ((sizeBytes + blockSize - 1) / blockSize);

        File file = new File(path);
        this.diskFile = file;
    }

    // Helpers pour affichage
    private static final String RESET = "\u001B[0m";
    private static final String DIM   = "\u001B[2m";
    private static final String BLUE  = "\u001B[34m";
    private static final String GREEN = "\u001B[32m";
    private static final String CYAN  = "\u001B[36m";
    private static final String YELL  = "\u001B[33m";

    private static void step(String title) {
        System.out.println(BLUE + "» " + title + RESET);
    }

    private static void ok(String msg) {
        System.out.println(GREEN + "  ✓ " + msg + RESET);
    }

    private static void info(String msg) {
        System.out.println(DIM + "    " + msg + RESET);
    }

    private static void progressBar(long done, long total, int width, String label) {
        double ratio = total == 0 ? 1.0 : Math.min(1.0, (double) done / total);
        int fill = (int) Math.round(ratio * width);
        String bar = "█".repeat(Math.max(0, fill)) + " ".repeat(Math.max(0, width - fill));
        int pct = (int) Math.round(ratio * 100);
        System.out.printf("\r%s[%s] %3d%% %s%s", CYAN, bar, pct, label == null ? "" : label, RESET);
        if (done == total) System.out.println();
    }

    private static String human(long bytes) {
        String[] units = {"B","KB","MB","GB","TB"};
        double b = bytes; int i = 0;
        while (b >= 1024 && i < units.length - 1) { b /= 1024; i++; }
        return String.format("%.1f %s", b, units[i]);
    }

    public void format(int inodeCount) throws IOException {
        long t0 = System.nanoTime();
        System.out.println(YELL + "=== MiniCryptFS: format ===" + RESET);

        step("Create disk image");
        createDisk();
        ok("File: " + diskFile.getName() + " (" + human(totalSizeBytes) + ")");

        step("Open image");
        openRaw();

        try {
            step("Write superblock");
            this.sb = new SuperBloc(blockSize, numBlocks, inodeCount, false);
            writeSuperBloc(sb);
            info("blockSize=" + sb.blockSize + " numBlocks=" + sb.numBlocks +
                " inodeCount=" + sb.inodeCount);
            info("inodeTable:  start=" + sb.inodeTableStart + " blocks=" + sb.inodeTableBlocks);
            info("inodeBitmap: start=" + sb.inodeBitmapStart + " blocks=" + sb.inodeBitmapBlocks);
            info("bitmap:      start=" + sb.dataBitmapStart + " blocks=" + sb.dataBitmapBlocks);
            info("data:        start=" + sb.dataStart + " blocks=" + (sb.numBlocks - sb.dataStart));

            if (sb.dataStart >= sb.numBlocks) {
                throw new IllegalStateException("Aucun bloc de données disponible : augmente la taille du disque ou réduis inodeCount.");
            }
            ok("Superblock written");

            step("Zero inode table");
            for (int b = 0; b < sb.inodeTableBlocks; b++) {
                beginEmptyBlock(sb.inodeTableStart + b).commit();
                progressBar(b + 1, sb.inodeTableBlocks, 28, null);
            }
            ok("Inode table cleared");

            step("Init inodeBitmap (all free)");
            byte[] zero = new byte[blockSize];
            for (int i = 0; i < sb.inodeBitmapBlocks; i++) {
                writeBlock(sb.inodeBitmapStart + i, zero);
                progressBar(i + 1, sb.inodeBitmapBlocks, 28, null);
            }
            ok("InodeBitmap zeroed");
            
            step("Init bitmap (all free)");
            for (int i = 0; i < sb.dataBitmapBlocks; i++) {
                writeBlock(sb.dataBitmapStart + i, zero);
                progressBar(i + 1, sb.dataBitmapBlocks, 28, null);
            }
            ok("Bitmap zeroed");

            step("Create root inode");
            int now = (int)(System.currentTimeMillis() / 1000L);
            int inodeIndex = allocInode();
            if (inodeIndex != 0) throw new IllegalStateException("Root inode should be 0");

            int b = allocDataBlock();
            BlockEditor be = beginEmptyBlock(b);
            writeDirEnt(be, 0, 0, TYPE_DIR, ".");
            writeDirEnt(be, 1, 0, TYPE_DIR, "..");
            be.commit();

            int inodeNo = 0; // racine
            writeInode(inodeNo, TYPE_DIR, 2 * DIRENT_SIZE, new int[]{b}, 0, now, now);




            // step("Zero data area");
            // int totalDataBlocks = sb.numBlocks - sb.dataStart;
            // byte[] zeroData = new byte[blockSize];

            // // Affichage plus fluide: mise à jour toutes les N itérations
            // final int tick = Math.max(1, totalDataBlocks / 200); // ~200 updates max
            // for (int i = 0; i < totalDataBlocks; i++) {
            //     writeBlock(sb.dataStart + i, zeroData);
            //     if ((i + 1) % tick == 0 || i == totalDataBlocks - 1) {
            //         progressBar(i + 1, totalDataBlocks, 40,
            //             " (" + (i + 1) + "/" + totalDataBlocks + " blocks)");
            //     }
            // }
            // ok("Data area zeroed");

            // (Optionnel) sync le file descriptor pour durabilité minimale
            try { raf.getFD().sync(); } catch (IOException ignore) {}

            long t1 = System.nanoTime();
            System.out.println(GREEN + "✔ Format completed in " +
                String.format("%.2f s", (t1 - t0) / 1e9) + RESET);

        } finally {
            close();
            info("Image closed");
        }
    }

    // 64 B par entrée : [0..3] inode(int), [4] type(byte), [5] namelen(byte), [6..7] pad,
    // [8..63] name (56 bytes, tronqué/pad 0)
    static final int DIRENT_SIZE = 64;
    static final byte TYPE_FILE = 1;
    static final byte TYPE_DIR  = 2;

    private void writeDirEnt(BlockEditor ed, int slot, int inode, byte type, String name) {
        int off = slot * DIRENT_SIZE;
        ed.putInt(off, inode)
        .putByte(off + 4, type);

        byte[] n = name.getBytes(StandardCharsets.UTF_8);
        int nlen = Math.min(56, n.length);
        ed.putByte(off + 5, nlen)
        .fill(off + 6, 2, 0)
        .putBytes(off + 8, n, nlen)
        .fill(off + 8 + nlen, 56 - nlen, 0);
    }



    public void freeDataBlock(int blockNo) throws IOException {
        int idx = blockNo - sb.dataStart;
        if (idx < 0 || idx >= (sb.numBlocks - sb.dataStart)) {
            throw new IllegalArgumentException("not a data block: " + blockNo);
        }

        int BPB = blockSize * 8; // bits per bitmap block
        int bi  = idx / BPB;             // lequel des blocs bitmap
        int bit = idx % BPB;             // quel bit dans ce bloc

        BlockEditor ed = beginBlock(sb.dataBitmapStart + bi);
        byte[] buf = ed.buffer();

        clearBit(buf, bit);
        ed.commit();
    }

    public void freeInode(int inodeNo) throws IOException{
        int idx = inodeNo;
        if (idx < 0 || idx >= (sb.inodeCount)) {
            throw new IllegalArgumentException("not a valid inodeNo " + inodeNo);
        }

        int BPB = blockSize * 8; // bits per bitmap block
        int bi  = idx / BPB;             // lequel des blocs bitmap
        int bit = idx % BPB;             // quel bit dans ce bloc

        BlockEditor ed = beginBlock(sb.inodeBitmapStart + bi);
        byte[] buf = ed.buffer();

        clearBit(buf, bit);
        ed.commit();
    }

    public int allocDataBlock() throws IOException {
        int BPB = blockSize * 8;
        int total = sb.numBlocks - sb.dataStart;

        for (int current = sb.dataBitmapStart; current < sb.dataBitmapStart + sb.dataBitmapBlocks; current++) {
            BlockEditor be = beginBlock(current);
            byte[] buf = be.buffer();
            int base = (current - sb.dataBitmapStart) * BPB;

            for (int i = 0; i < buf.length; i++) {
                int v = buf[i] & 0xFF;
                for (int b = 0; b < 8; b++) {
                    int idxInBlock = i * 8 + b;
                    int globalIdx  = base + idxInBlock;
                    if (globalIdx >= total) break; // padding, ignorer

                    boolean isSet = (v & (1 << (7 - b))) != 0; // MSB-first
                    if (!isSet) {
                        setBit(buf, idxInBlock);
                        be.commit();
                        int blockNo = sb.dataStart + globalIdx;
                        return blockNo;
                    }
                }
            }
        }
        throw new IOException("No space left on device");
    }

    public int allocInode() throws IOException {
        int BPB = blockSize * 8; // Bits per bitmap block
        int total = sb.inodeCount;

        for (int current = sb.inodeBitmapStart; current < sb.inodeBitmapStart + sb.inodeBitmapBlocks; current++) {
            BlockEditor be = beginBlock(current);
            byte[] buf = be.buffer();
            int base = (current - sb.inodeBitmapStart) * BPB;

            for (int i = 0; i < buf.length; i++) {
                int v = buf[i] & 0xFF;
                for (int b = 0; b < 8; b++) {
                    int idxInBlock = i * 8 + b;
                    int globalIdx  = base + idxInBlock;
                    if (globalIdx >= total) break; // padding, ignorer

                    boolean isSet = (v & (1 << (7 - b))) != 0; // MSB-first
                    if (!isSet) {
                        setBit(buf, idxInBlock);
                        be.commit();
                        return globalIdx; // numéro d’inode
                    }
                }
            }
        }
        throw new IOException("No free inode available");
    }


    
    
    private static void setBit(byte[] buf, int bitIndex) {
        int byteIndex = bitIndex >> 3;
        int mask      = 1 << (7 - (bitIndex & 7));
        buf[byteIndex] |= mask;
    }

    private static void clearBit(byte[] buf, int bitIndex) {
        int byteIndex = bitIndex >> 3;            // bitIndex / 8
        int mask      = 1 << (7 - (bitIndex & 7)); // bit de poids fort = bit 0
        buf[byteIndex] &= ~mask;                  // met ce bit à 0
    }




    public BlockEditor beginBlock(int blockNo) throws IOException {
        byte[] buf = readBlock(blockNo);              // charge le bloc existant
        return new BlockEditor(this, blockNo, buf, blockSize);
    }

    public BlockEditor beginEmptyBlock(int blockNo) {
        byte[] buf = new byte[blockSize];             // bloc vierge
        return new BlockEditor(this, blockNo, buf, blockSize);
    }

    public void writeInode(int inodeIndex, byte type, int size, int[] direct, int indirect, int ctime, int mtime) throws IOException {
        int inodesPerBlock = blockSize / 64;
        int blockNo  = sb.inodeTableStart + (inodeIndex / inodesPerBlock);
        int offset   = (inodeIndex % inodesPerBlock) * 64;


        BlockEditor editor = beginBlock(blockNo);

        editor.putByte(offset, type);
        editor.putInt(offset + 4, size);

        // écrire direct[]
        for (int i = 0; i < 10; i++) {
            int val = (direct != null && i < direct.length) ? direct[i] : 0;
            editor.putInt(offset + 8 + (i * 4), val);
        }

        editor.putInt(offset + 48, indirect);
        editor.putInt(offset + 52, ctime);
        editor.putInt(offset + 56, mtime);
        editor.putInt(offset + 60, 0); // padding

        editor.commit();
    }

    public Inode readInode(int inodeIndex) throws IOException {
        int inodesPerBlock = blockSize / 64;
        int blockNo = sb.inodeTableStart + (inodeIndex / inodesPerBlock);
        int offset  = (inodeIndex % inodesPerBlock) * 64;

        BlockEditor ed = beginBlock(blockNo);
        Inode inode = new Inode();

        inode.type = ed.getByte(offset);
        inode.size = ed.getInt(offset + 4);

        inode.direct = new int[10];
        for (int i = 0; i < 10; i++) {
            inode.direct[i] = ed.getInt(offset + 8 + (i * 4));
        }

        inode.indirect = ed.getInt(offset + 48);
        inode.ctime = ed.getInt(offset + 52);
        inode.mtime = ed.getInt(offset + 56);
        // padding à 60..63 ignoré

        return inode;
    }

    public void listDir(int inodeIndex) throws IOException {
        Inode dir = readInode(inodeIndex);
        if (dir.type != TYPE_DIR) {
            throw new IOException("Inode " + inodeIndex + " n'est pas un répertoire");
        }
        int bytesRead = 0;
        for (int ptr : dir.direct) {
            if (ptr == 0) continue; // pas de bloc
            BlockEditor be = beginBlock(ptr);
            int entries = blockSize / DIRENT_SIZE;
            for (int i = 0; i < entries; i++) {
                int off = i * DIRENT_SIZE;
                int childInode = be.getInt(off);
                byte entryType = be.getByte(off + 4);
                int nameLen = be.getByte(off + 5) & 0xFF;
                if (childInode == 0 && nameLen == 0) continue; // slot vide

                String name = new String(be.getBytes(off + 8, nameLen), java.nio.charset.StandardCharsets.UTF_8);
                System.out.printf("%-3d %-5s %s\n", childInode, 
                    (entryType == TYPE_DIR ? "DIR" : "FILE"), name);
                bytesRead++;
            }
        }
        if (bytesRead == 0) {
            System.out.println("(vide)");
        }
    }

    public void addDirEnt(int dirInodeIndex, int childInodeIndex, byte childType, String name) throws IOException {
        if (name.length() > 56) throw new IOException("Nom trop long: " + name.length() + " > 56");

        Inode dir = readInode(dirInodeIndex);
        if (dir.type != TYPE_DIR) {
            throw new IOException("Inode " + dirInodeIndex + " n'est pas un répertoire");
        }

        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        int nlen = nameBytes.length;

        // Parcourir les blocs directs
        for (int i = 0; i < dir.direct.length; i++) {
            int blk = dir.direct[i];

            // Si pas de bloc → en allouer un et l'assigner
            if (blk == 0) {
                blk = allocDataBlock();
                dir.direct[i] = blk;
                dir.size += blockSize; // taille logique du répertoire
                writeInode(dirInodeIndex, dir.type, dir.size, dir.direct, dir.indirect, dir.ctime, dir.mtime);
            }

            BlockEditor be = beginBlock(blk);
            int entries = blockSize / DIRENT_SIZE;

            for (int slot = 0; slot < entries; slot++) {
                int off = slot * DIRENT_SIZE;
                int existingInode = be.getInt(off);
                int existingNameLen = be.getByte(off + 5) & 0xFF;

                // Slot libre si inode=0 et nameLen=0
                if (existingInode == 0 && existingNameLen == 0) {
                    be.putInt(off, childInodeIndex)
                    .putByte(off + 4, childType)
                    .putByte(off + 5, nlen)
                    .fill(off + 6, 2, 0) // pad
                    .putBytes(off + 8, nameBytes, nlen)
                    .fill(off + 8 + nlen, 56 - nlen, 0);
                    be.commit();
                    return;
                }
            }
        }

        throw new IOException("Répertoire plein, aucun slot libre");
    }

    public void writeFile(int inodeIndex, byte[] data) throws IOException {
        Inode inode = readInode(inodeIndex);
        if (inode.type != TYPE_FILE) {
            throw new IOException("Inode " + inodeIndex + " n'est pas un fichier");
        }

        int bytesRemaining = data.length;
        int dataOffset = 0;
        int blocksNeeded = (data.length + blockSize - 1) / blockSize;

        for (int i = 0; i < blocksNeeded && i < inode.direct.length; i++) {
            if (inode.direct[i] == 0) {
                inode.direct[i] = allocDataBlock();
            }
            BlockEditor be = beginEmptyBlock(inode.direct[i]);

            int bytesToWrite = Math.min(blockSize, bytesRemaining);
            be.putBytes(0, data, dataOffset, bytesToWrite);
            be.commit();

            dataOffset += bytesToWrite;
            bytesRemaining -= bytesToWrite;
        }

        inode.size = data.length;
        inode.mtime = (int) (System.currentTimeMillis() / 1000L);
        writeInode(inodeIndex, inode.type, inode.size, inode.direct, inode.indirect, inode.ctime, inode.mtime);
    }

    public byte[] readFile(int inodeIndex) throws IOException {
        Inode inode = readInode(inodeIndex);
        if (inode.type != TYPE_FILE) {
            throw new IOException("Inode " + inodeIndex + " n'est pas un fichier");
        }

        byte[] data = new byte[inode.size];
        int bytesRemaining = inode.size;
        int dataOffset = 0;

        for (int ptr : inode.direct) {
            if (ptr == 0) break;
            int bytesToRead = Math.min(blockSize, bytesRemaining);
            BlockEditor be = beginBlock(ptr);
            System.arraycopy(be.buffer(), 0, data, dataOffset, bytesToRead);
            dataOffset += bytesToRead;
            bytesRemaining -= bytesToRead;
            if (bytesRemaining <= 0) break;
        }

        return data;
    }






    // Écrit le superbloc (bloc 0) avec checksum
    private void writeSuperBloc(SuperBloc sb) throws IOException {
        byte[] raw = sb.toBytes();
        if (raw.length > sb.blockSize) {
            throw new IOException("Superbloc dépasse blockSize (" + raw.length + " > " + sb.blockSize + ")");
        }
        byte[] block0 = new byte[sb.blockSize];
        System.arraycopy(raw, 0, block0, 0, raw.length);
        raf.seek(0);
        raf.write(block0);
        raf.getFD().sync();
    }

    // Lit + vérifie superbloc, puis valide le layout
    private SuperBloc readSuperBloc() throws IOException {
        byte[] block0 = new byte[blockSize]; // utilise ton field blockSize déjà défini
        raf.seek(0);
        int r = raf.read(block0);
        if (r < block0.length) throw new IOException("Impossible de lire le bloc 0 (" + r + " < " + block0.length + ")");

        SuperBloc sb;
        try {
            sb = SuperBloc.fromBytes(block0);
        } catch (IllegalArgumentException iae) {
            throw new IOException("Superbloc invalide: " + iae.getMessage(), iae);
        }

        validateLayout(sb);
        return sb;
    }

    // Vérifie bornes + pas de chevauchement + cohérence tailles
    private void validateLayout(SuperBloc sb) throws IOException {
        // bornes
        checkRange("inodeTable", sb.inodeTableStart, sb.inodeTableBlocks, sb.numBlocks);
        checkRange("dataBitmap", sb.dataBitmapStart, sb.dataBitmapBlocks, sb.numBlocks);
        checkRange("data", sb.dataStart, sb.dataBlocks, sb.numBlocks);

        // si tu as un bitmap d'inodes
        checkRange("inodeBitmap", sb.inodeBitmapStart, sb.inodeBitmapBlocks, sb.numBlocks);

        // Pas de chevauchement
        mustNotOverlap("inodeTable", sb.inodeTableStart, sb.inodeTableBlocks,
                    "dataBitmap", sb.dataBitmapStart, sb.dataBitmapBlocks);
        mustNotOverlap("inodeTable", sb.inodeTableStart, sb.inodeTableBlocks,
                    "data", sb.dataStart, sb.dataBlocks);
        mustNotOverlap("dataBitmap", sb.dataBitmapStart, sb.dataBitmapBlocks,
                    "data", sb.dataStart, sb.dataBlocks);

        // si inodeBitmap existe
        mustNotOverlap("inodeBitmap", sb.inodeBitmapStart, sb.inodeBitmapBlocks,
                    "inodeTable", sb.inodeTableStart, sb.inodeTableBlocks);
        mustNotOverlap("inodeBitmap", sb.inodeBitmapStart, sb.inodeBitmapBlocks,
                    "dataBitmap", sb.dataBitmapStart, sb.dataBitmapBlocks);
        mustNotOverlap("inodeBitmap", sb.inodeBitmapStart, sb.inodeBitmapBlocks,
                    "data", sb.dataStart, sb.dataBlocks);

        // Cohérence basique: tout tient après le superbloc (bloc 0)
        if (sb.inodeTableStart < 1) throw new IOException("inodeTableStart doit être >= 1");
        if (sb.dataBitmapStart < 1) throw new IOException("dataBitmapStart doit être >= 1");
        if (sb.dataStart < 1) throw new IOException("dataStart doit être >= 1");

        // Optionnel: vérifier que le nb de blocs data correspond au reste
        // (si tu calcules dataBlocks à partir de numBlocks - zones meta)
    }

    private void checkRange(String name, int start, int blocks, int numBlocks) throws IOException {
        if (blocks < 0) throw new IOException(name + ": blocks négatif");
        if (blocks == 0) return; // autorise sections absentes
        long end = (long) start + (long) blocks; // évite overflow
        if (start < 0 || end > numBlocks) {
            throw new IOException(name + ": hors bornes [start=" + start + ", blocks=" + blocks + "] numBlocks=" + numBlocks);
        }
    }

    private void mustNotOverlap(String n1, int s1, int b1, String n2, int s2, int b2) throws IOException {
        if (b1 == 0 || b2 == 0) return;
        int e1 = s1 + b1; // half-open
        int e2 = s2 + b2;
        boolean overlap = !(e1 <= s2 || e2 <= s1);
        if (overlap) {
            throw new IOException("Chevauchement " + n1 + " [" + s1 + "," + e1 + ") avec " + n2 + " [" + s2 + "," + e2 + ")");
        }
    }




    public void createDisk() throws IOException{
        try (RandomAccessFile f = new RandomAccessFile(diskFile, "rw")){
            f.setLength( (long) numBlocks * blockSize);
        }
    }

    // Ouvre le fichier mais ne lit pas le FS
    public void openRaw() throws IOException {
        if (raf == null) raf = new RandomAccessFile(diskFile, "rw");
    }

    // Ouvre et charge le superbloc (pour usage normal)
    public void openFS() throws IOException {
        openRaw();
        this.sb = readSuperBloc(); // Vérifications complètes
    }


    public void close() throws IOException {
        if (raf != null){
            raf.close();
            raf = null;
        }
    }

    public void writeBlock(int blockNo, byte[] data) throws IOException{
        if (data.length > blockSize) throw new IllegalArgumentException("block size mismatch");
        if (blockNo < 0 || blockNo >= numBlocks) throw new IllegalArgumentException("block out of range");
        raf.seek( (long) blockNo * blockSize);
        raf.write(data);
    }

    public byte[] readBlock(int blockNo) throws IOException {
        if (blockNo < 0 || blockNo >= numBlocks) throw new IllegalArgumentException("block out of range");
        byte[] buf = new byte[blockSize];
        raf.seek( (long) blockNo * blockSize);
        raf.readFully(buf);
        return buf;
    }

    public int getNumBlocks() {
        return numBlocks;
    }

    public long getTotalSizeBytes() {
        return totalSizeBytes;
    }

    public int getBlockSize() {
        return blockSize;
    }
}

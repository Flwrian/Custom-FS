import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.zip.CRC32;

public class SuperBloc {

    // Magic number
    public int magic;

    // Version
    public int version;

    public int blockSize;
    public int numBlocks;
    
    public int inodeCount;         // combien d’inodes au total
    public int inodeTableBlocks;   // combien de blocs occupés par la table d’inodes
    public int inodeTableStart;
    public int inodeBitmapStart;
    public int inodeBitmapBlocks;
    public int dataBitmapStart;        // numéro du bloc où commence le bitmap
    public int dataBitmapBlocks;
    public int dataStart;          // numéro du bloc où commence la zone de données
    public int dataBlocks;

    public long checksum;

    public static final int SIZE = 60;

    public static final int MAGIC = 0x53_46_43_4D; // "MCFS" en ASCII
    public static final int VERSION = 1;


    public SuperBloc(int blockSize, int numBlocks, int inodeCount, boolean load) {

        this.magic = MAGIC;
        this.version = VERSION;

        this.blockSize = blockSize;
        this.numBlocks = numBlocks;
        this.inodeCount = inodeCount;

        // si on load pas on calcule les autres propriétés
        if(!load){
            computeLayout();
        }
    }

    public void computeLayout(){
        int inodeSize = 64;
        this.inodeTableStart = 1; // juste après le superbloc
        this.inodeTableBlocks = ceilDiv(inodeCount * inodeSize, blockSize);

        int bitsPerBitmapBlock = blockSize * 8;

        this.inodeBitmapStart = inodeTableStart + inodeTableBlocks;
        this.inodeBitmapBlocks = ceilDiv(inodeCount, bitsPerBitmapBlock);

        this.dataBitmapStart = inodeBitmapStart + inodeBitmapBlocks;
        this.dataBitmapBlocks = Math.max(1, ceilDiv(numBlocks - 1 - inodeTableBlocks - inodeBitmapBlocks, bitsPerBitmapBlock));
        this.dataStart = dataBitmapStart + dataBitmapBlocks;

        // Sanity
        int dataBlocks = numBlocks - 1 - inodeTableBlocks - dataBitmapBlocks - inodeBitmapBlocks;
        if (dataBlocks < 0) {
            throw new IllegalStateException("Disque trop petit (trop d'inodes ?)");
        }
        if ((long) dataBitmapBlocks * bitsPerBitmapBlock < dataBlocks) {
            throw new AssertionError("Calcul bitmapBlocks incorrect (invariant non satisfait)");
        }
        this.dataBlocks = dataBlocks;

        if (dataStart >= numBlocks) throw new IllegalStateException("dataStart out of range");
    }

    private static int ceilDiv(int a, int b) {
        if (b <= 0) throw new IllegalArgumentException();
        return (a + b - 1) / b;
    }

        // ---- Sérialisation: Big Endian, checksum CRC32 ----
    public byte[] toBytes() {
        ByteBuffer bb = ByteBuffer.allocate(SIZE).order(ByteOrder.BIG_ENDIAN);
        
        bb.putInt(magic);
        bb.putInt(version);
        bb.putInt(blockSize);
        bb.putInt(numBlocks);
        bb.putInt(inodeCount);

        bb.putInt(inodeTableStart);
        bb.putInt(inodeTableBlocks);

        bb.putInt(dataBitmapStart);
        bb.putInt(dataBitmapBlocks);

        bb.putInt(dataStart);
        bb.putInt(dataBlocks);

        bb.putInt(inodeBitmapStart);
        bb.putInt(inodeBitmapBlocks);

        // Placeholder checksum (sera écrit après calcul)
        bb.putLong(0L);

        // Calcule CRC32 sur tout sauf le champ checksum (les SIZE-8 premiers octets)
        CRC32 crc = new CRC32();
        byte[] raw = bb.array();
        crc.update(raw, 0, SIZE - 8);
        long sum = crc.getValue();

        // Écrit checksum en fin
        bb.position(SIZE - 8);
        bb.putLong(sum);
        checksum = sum;

        return bb.array();
    }

    public static SuperBloc fromBytes(byte[] raw) throws IllegalArgumentException {
        if (raw.length < SIZE)
            throw new IllegalArgumentException("Superbloc tronqué: " + raw.length + " < " + SIZE);

        ByteBuffer bb = ByteBuffer.wrap(raw).order(ByteOrder.BIG_ENDIAN);

        int magic = bb.getInt();
        int version = bb.getInt();
        int blockSize = bb.getInt();
        int numBlocks = bb.getInt();
        int inodeCount = bb.getInt();

        SuperBloc sb = new SuperBloc(blockSize, numBlocks, inodeCount, true);
        sb.magic = magic;
        sb.version = version;

        sb.inodeTableStart = bb.getInt();
        sb.inodeTableBlocks = bb.getInt();

        sb.dataBitmapStart = bb.getInt();
        sb.dataBitmapBlocks = bb.getInt();

        sb.dataStart = bb.getInt();
        sb.dataBlocks = bb.getInt();

        sb.inodeBitmapStart = bb.getInt();
        sb.inodeBitmapBlocks = bb.getInt();

        sb.checksum = bb.getLong();

        // Vérif magic/version
        if (sb.magic != MAGIC)
            throw new IllegalArgumentException("Bad FS magic: " + Integer.toHexString(sb.magic));
        if (sb.version != VERSION)
            throw new IllegalArgumentException("Unsupported FS version: " + sb.version);

        // Recalcule CRC
        CRC32 crc = new CRC32();
        crc.update(raw, 0, SIZE - 8);
        long expected = crc.getValue();
        if (expected != sb.checksum) {
            throw new IllegalArgumentException("Superbloc checksum mismatch: expected " + expected + " got " + sb.checksum);
        }

        // Sanity rapides
        if (sb.blockSize <= 0 || (sb.blockSize & (sb.blockSize - 1)) != 0)
            throw new IllegalArgumentException("blockSize doit être une puissance de 2 > 0");
        if (sb.numBlocks < 8)
            throw new IllegalArgumentException("numBlocks trop petit: " + sb.numBlocks);
        if (sb.inodeCount <= 0)
            throw new IllegalArgumentException("inodeCount invalide: " + sb.inodeCount);

        return sb;
    }

}
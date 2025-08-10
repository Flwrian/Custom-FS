public class Inode {
    public byte type;      // TYPE_FILE / TYPE_DIR
    public int size;       // en octets
    public int[] direct;   // 10 pointeurs directs
    public int indirect;   // pointeur indirect
    public int ctime;      // epoch sec
    public int mtime;      // epoch sec

    @Override
    public String toString() {
        return String.format("Inode[type=%d, size=%d, direct=%s, indirect=%d, ctime=%d, mtime=%d]",
            type, size, java.util.Arrays.toString(direct), indirect, ctime, mtime);
    }
}

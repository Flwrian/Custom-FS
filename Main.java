import java.nio.charset.StandardCharsets;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);
        FS fs = null;

        System.out.println("=== MiniCryptFS ===");
        System.out.print("Nouveau disque (n) ou ouvrir existant (o) ? ");
        String mode = sc.nextLine().trim().toLowerCase();

        if (mode.equals("n")) {
            System.out.print("Chemin du disque (ex: disk.img) : ");
            String path = sc.nextLine().trim();
            System.out.print("Taille en Mo : ");
            long sizeMo = Long.parseLong(sc.nextLine().trim());
            System.out.print("Nombre d'inodes : ");
            int inodeCount = Integer.parseInt(sc.nextLine().trim());

            fs = new FS(sizeMo * 1024 * 1024L, path);
            fs.createDisk();
            fs.format(inodeCount);
            fs.openFS();

        } else if (mode.equals("o")) {
            System.out.print("Chemin du disque : ");
            String path = sc.nextLine().trim();

            // taille : on déduit du fichier
            java.io.File f = new java.io.File(path);
            if (!f.exists()) {
                System.err.println("Fichier inexistant");
                return;
            }
            fs = new FS(f.length(), path);
            fs.openFS();

        } else {
            System.out.println("Choix invalide");
            return;
        }

        System.out.println("Commandes: ls, touch <nom> <contenu>, cat <nom>, exit");

        while (true) {
            System.out.print("> ");
            String line = sc.nextLine().trim();
            if (line.isEmpty()) continue;
            String[] parts = line.split(" ", 3);
            String cmd = parts[0];

            try {
                switch (cmd) {
                    case "ls":
                        fs.listDir(0);
                        break;

                    case "touch":
                        if (parts.length < 3) {
                            System.out.println("Usage: touch <nom> <contenu>");
                            break;
                        }
                        String name = parts[1];
                        String content = parts[2];
                        int newInode = fs.allocInode();
                        int now = (int) (System.currentTimeMillis() / 1000L);
                        fs.writeInode(newInode, FS.TYPE_FILE, 0, new int[10], 0, now, now);
                        fs.writeFile(newInode, content.getBytes(StandardCharsets.UTF_8));
                        fs.addDirEnt(0, newInode, FS.TYPE_FILE, name);
                        break;

                    case "cat":
                        if (parts.length < 2) {
                            System.out.println("Usage: cat <nom>");
                            break;
                        }
                        Inode dir = fs.readInode(0);
                        int inodeIndex = -1;
                        for (int ptr : dir.direct) {
                            if (ptr == 0) continue;
                            BlockEditor be = fs.beginBlock(ptr);
                            int entries = fs.getBlockSize() / FS.DIRENT_SIZE;
                            for (int i = 0; i < entries; i++) {
                                int off = i * FS.DIRENT_SIZE;
                                int childInode = be.getInt(off);
                                int nameLen = be.getByte(off + 5) & 0xFF;
                                String fname = new String(be.getBytes(off + 8, nameLen), StandardCharsets.UTF_8);
                                if (fname.equals(parts[1])) {
                                    inodeIndex = childInode;
                                    break;
                                }
                            }
                        }
                        if (inodeIndex == -1) {
                            System.out.println("Fichier introuvable");
                        } else {
                            byte[] data = fs.readFile(inodeIndex);
                            System.out.println(new String(data, StandardCharsets.UTF_8));
                        }
                        break;

                    case "exit":
                        return;

                    default:
                        System.out.println("Commande inconnue");
                        break;
                }
            } catch (Exception e) {
                System.err.println("Erreur: " + e.getMessage());
            }
        }
    }
}

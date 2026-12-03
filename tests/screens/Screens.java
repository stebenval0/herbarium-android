import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;

/**
 * Looks at what tests/screens/run.sh collected (build/screens/*.png and dumps/*.xml) and fails on:
 *  - text that runs to the edge of the screen (a sign it is cut off),
 *  - two controls, or two pieces of text, on top of each other (neither inside the other),
 *  - a screenshot that differs from its approved golden in tests/golden/ (side-by-side image in build/screens/diff/).
 * Screens with no golden yet are listed for the owner to look at; nothing becomes a golden without that approval.
 *
 *   java Screens build/screens tests/golden
 */
public class Screens {
    static final double DIFF_LIMIT = 0.005;     // more than 0.5% of pixels changed is a difference
    static final int EDGE = 2;                  // px from the screen edge that counts as touching it

    static final class Node {
        final String text, desc, cls, pkg; final boolean clickable; final int x0, y0, x1, y1;
        List<String> path = List.of();     // the classes of its ancestors with their place among siblings, root first: "FrameLayout#0"
        Node(String text, String desc, String cls, String pkg, boolean clickable, int x0, int y0, int x1, int y1) {
            this.text = text; this.desc = desc; this.cls = cls; this.pkg = pkg; this.clickable = clickable; this.x0 = x0; this.y0 = y0; this.x1 = x1; this.y1 = y1;
        }
        /** True when the two are in different layers of a FrameLayout (stacked on purpose, e.g. Home's pages). */
        boolean layeredWith(Node o) {
            int i = 0; while (i < path.size() && i < o.path.size() && path.get(i).equals(o.path.get(i))) i++;
            if (i == 0 || i >= path.size() || i >= o.path.size()) return false;
            return path.get(i - 1).startsWith("android.widget.FrameLayout#") || path.get(i - 1).startsWith("android.widget.ScrollView#");
        }
        String label() { return !text.isEmpty() ? "\"" + cut(text) + "\"" : !desc.isEmpty() ? "[" + cut(desc) + "]" : cls.replaceAll(".*\\.", ""); }
        boolean inside(Node o) { return x0 >= o.x0 && y0 >= o.y0 && x1 <= o.x1 && y1 <= o.y1; }
        int overlap(Node o) { int w = Math.min(x1, o.x1) - Math.max(x0, o.x0), h = Math.min(y1, o.y1) - Math.max(y0, o.y0); return w > 0 && h > 0 ? w * h : 0; }
        int area() { return Math.max(0, x1 - x0) * Math.max(0, y1 - y0); }
    }
    static String cut(String s) { s = s.replace('\n', ' '); return s.length() > 40 ? s.substring(0, 40) + "…" : s; }

    /** The nodes of a uiautomator dump: only Herbarium's, each with its ancestry. */
    static List<Node> nodes(File xml) throws Exception {
        org.w3c.dom.Document d = javax.xml.parsers.DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml);
        List<Node> out = new ArrayList<>();
        walk(d.getDocumentElement(), new ArrayList<>(), out);
        return out;
    }
    static final Pattern BOUNDS = Pattern.compile("\\[(-?\\d+),(-?\\d+)\\]\\[(-?\\d+),(-?\\d+)\\]");
    private static void walk(org.w3c.dom.Element e, List<String> path, List<Node> out) {
        if (e.getTagName().equals("node") && e.getAttribute("package").equals("com.herbarium.home")) {
            Matcher b = BOUNDS.matcher(e.getAttribute("bounds"));
            if (b.find()) {
                int x0 = Integer.parseInt(b.group(1)), y0 = Integer.parseInt(b.group(2)), x1 = Integer.parseInt(b.group(3)), y1 = Integer.parseInt(b.group(4));
                if (x1 > x0 && y1 > y0) {
                    Node n = new Node(e.getAttribute("text"), e.getAttribute("content-desc"), e.getAttribute("class"), e.getAttribute("package"), "true".equals(e.getAttribute("clickable")), x0, y0, x1, y1);
                    n.path = new ArrayList<>(path); out.add(n);
                }
            }
        }
        org.w3c.dom.NodeList kids = e.getChildNodes();
        for (int i = 0; i < kids.getLength(); i++) if (kids.item(i) instanceof org.w3c.dom.Element k) {
            List<String> p = new ArrayList<>(path); p.add(e.getAttribute("class") + "#" + k.getAttribute("index"));
            walk(k, p, out);
        }
    }

    /** Problems a dump shows, in words. Pure, so it can be tested. */
    static List<String> problems(List<Node> ns, int width) {
        List<String> p = new ArrayList<>();
        for (Node n : ns) {
            if (n.text.isEmpty()) continue;
            boolean left = n.x0 <= EDGE, right = n.x1 >= width - EDGE;
            if (left != right) p.add("text runs to the screen edge: " + n.label() + " at x " + n.x0 + "-" + n.x1);
        }
        for (int i = 0; i < ns.size(); i++) for (int j = i + 1; j < ns.size(); j++) {
            Node a = ns.get(i), b = ns.get(j);
            boolean controls = a.clickable && b.clickable, texts = !a.text.isEmpty() && !b.text.isEmpty();
            if (!controls && !texts) continue;
            if (a.inside(b) || b.inside(a) || a.layeredWith(b)) continue;
            int ov = a.overlap(b);
            if (ov > 0 && ov * 20 > Math.min(a.area(), b.area()))     // more than 5% of the smaller one is covered
                p.add((controls ? "controls" : "text") + " on top of each other: " + a.label() + " and " + b.label());
        }
        return p;
    }

    /** Fraction of pixels that differ noticeably. Different sizes count as entirely different. */
    static double diff(BufferedImage a, BufferedImage b) {
        if (a.getWidth() != b.getWidth() || a.getHeight() != b.getHeight()) return 1;
        long changed = 0;
        for (int y = 0; y < a.getHeight(); y++) for (int x = 0; x < a.getWidth(); x++) {
            int p = a.getRGB(x, y), q = b.getRGB(x, y);
            int d = Math.abs((p >> 16 & 255) - (q >> 16 & 255)) + Math.abs((p >> 8 & 255) - (q >> 8 & 255)) + Math.abs((p & 255) - (q & 255));
            if (d > 24) changed++;
        }
        return changed / (double) (a.getWidth() * a.getHeight());
    }

    static void sideBySide(BufferedImage gold, BufferedImage now, File to) throws Exception {
        BufferedImage s = new BufferedImage(gold.getWidth() + now.getWidth(), Math.max(gold.getHeight(), now.getHeight()), BufferedImage.TYPE_INT_RGB);
        s.getGraphics().drawImage(gold, 0, 0, null); s.getGraphics().drawImage(now, gold.getWidth(), 0, null);
        to.getParentFile().mkdirs(); ImageIO.write(s, "png", to);
    }

    static void selfTest() {
        List<Node> ok = List.of(new Node("Phone", "", "TextView", "", true, 40, 100, 340, 200), new Node("Texts", "", "TextView", "", true, 380, 100, 680, 200));
        List<Node> clash = List.of(new Node("Phone", "", "TextView", "", true, 40, 100, 400, 200), new Node("Texts", "", "TextView", "", true, 300, 100, 680, 200));
        List<Node> edge = List.of(new Node("A very long name that runs", "", "TextView", "", false, 40, 100, 720, 140));
        List<Node> nested = List.of(new Node("", "", "LinearLayout", "", true, 0, 0, 720, 400), new Node("Open", "", "TextView", "", true, 40, 40, 300, 120));
        if (!problems(ok, 720).isEmpty() || problems(clash, 720).size() != 1 || problems(edge, 720).size() != 1 || !problems(nested, 720).isEmpty())
            throw new AssertionError("Screens.problems self-test failed");
    }

    public static void main(String[] a) throws Exception {
        selfTest();
        File dir = new File(a[0]), gold = new File(a.length > 1 ? a[1] : "tests/golden");
        File[] pngs = dir.listFiles((d, n) -> n.endsWith(".png"));
        if (pngs == null || pngs.length == 0) { System.err.println("no screenshots in " + dir); System.exit(1); }
        java.util.Arrays.sort(pngs);
        int bad = 0; List<String> unapproved = new ArrayList<>();
        StringBuilder report = new StringBuilder();
        for (File png : pngs) {
            String name = png.getName().replace(".png", "");
            BufferedImage now = ImageIO.read(png);
            File xml = new File(dir, "dumps/" + name + ".xml");
            List<String> p = xml.exists() ? problems(nodes(xml), now.getWidth()) : List.of("no view dump (screen may not have opened)");
            File g = new File(gold, png.getName());
            if (g.exists()) {
                BufferedImage gi = ImageIO.read(g); double d = diff(gi, now);
                if (d > DIFF_LIMIT) { p = new ArrayList<>(p); p.add(String.format("differs from its golden (%.1f%% of pixels)", d * 100)); sideBySide(gi, now, new File(dir, "diff/" + png.getName())); }
            } else unapproved.add(name);
            if (!p.isEmpty()) { bad++; report.append(name).append('\n'); for (String s : p) report.append("  ").append(s).append('\n'); }
        }
        Files.writeString(new File(dir, "report.txt").toPath(), report.toString());
        System.out.print(report);
        System.out.println("screens: " + pngs.length + " looked at, " + bad + " with problems" + (unapproved.isEmpty() ? "" : ", " + unapproved.size() + " without an approved golden (for the owner to look at)"));
        if (bad > 0) System.exit(1);
    }
}

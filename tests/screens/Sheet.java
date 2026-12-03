import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** A contact sheet: several screenshots side by side, scaled to one height, for looking at many at once.
 *  java Sheet out.png height a.png b.png … */
public class Sheet {
    public static void main(String[] a) throws Exception {
        int h = Integer.parseInt(a[1]), n = a.length - 2, gap = 8;
        BufferedImage[] im = new BufferedImage[n]; int w = 0;
        for (int i = 0; i < n; i++) { im[i] = ImageIO.read(new File(a[i + 2])); w += im[i].getWidth() * h / im[i].getHeight() + gap; }
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics(); g.setColor(Color.DARK_GRAY); g.fillRect(0, 0, w, h);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        int x = 0;
        for (BufferedImage b : im) { int bw = b.getWidth() * h / b.getHeight(); g.drawImage(b, x, 0, bw, h, null); x += bw + gap; }
        ImageIO.write(out, "png", new File(a[0]));
    }
}

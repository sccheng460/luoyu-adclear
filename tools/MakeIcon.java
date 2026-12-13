import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** 落念ad 图标生成（纯 JDK，无第三方依赖，CI 可直接跑）。
 *  浅薄荷渐变底 + 白色盾牌 + AD 粉斜杠 + 粉爱心/小叶子。
 *  用法: java tools/MakeIcon.java [repo_root] [preview_path] */
public class MakeIcon {
    static final int S = 1024;
    static final Color MINT_TOP = new Color(223, 245, 234);
    static final Color MINT_BOTTOM = new Color(169, 230, 201);
    static final Color TEAL = new Color(13, 148, 136);
    static final Color PINK = new Color(244, 114, 182);
    static final Color LEAF = new Color(52, 199, 123);

    static Path2D shield(double cx, double cy, double w, double h) {
        Path2D p = new Path2D.Double();
        p.moveTo(cx - w / 2, cy - h / 2 + h * 0.02);
        p.quadTo(cx, cy - h / 2 - h * 0.06, cx + w / 2, cy - h / 2 + h * 0.02);
        p.quadTo(cx + w / 2, cy + h * 0.18, cx, cy + h / 2);
        p.quadTo(cx - w / 2, cy + h * 0.18, cx - w / 2, cy - h / 2 + h * 0.02);
        p.closePath();
        return p;
    }

    static Path2D heart(double cx, double cy, double size) {
        Path2D p = new Path2D.Double();
        for (int i = 0; i <= 60; i++) {
            double t = 2 * Math.PI * i / 60;
            double x = 16 * Math.pow(Math.sin(t), 3);
            double y = 13 * Math.cos(t) - 5 * Math.cos(2 * t)
                    - 2 * Math.cos(3 * t) - Math.cos(4 * t);
            double px = cx + x * size / 32;
            double py = cy - y * size / 32;
            if (i == 0) p.moveTo(px, py); else p.lineTo(px, py);
        }
        p.closePath();
        return p;
    }

    static void drawForeground(Graphics2D g, double scale) {
        double cx = S / 2.0, cy = S / 2.0;
        double w = 560 * scale, h = 640 * scale;
        // 盾牌
        Path2D sh = shield(cx, cy, w, h);
        g.setColor(Color.WHITE);
        g.fill(sh);
        g.setColor(TEAL);
        g.setStroke(new BasicStroke((float) (26 * scale)));
        g.draw(sh);
        // AD 字样
        g.setColor(TEAL);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, (int) (230 * scale)));
        FontMetrics fm = g.getFontMetrics();
        String ad = "AD";
        g.drawString(ad, (float) (cx - fm.stringWidth(ad) / 2.0),
                (float) (cy + fm.getAscent() / 2.0 - 10 * scale));
        // 粉色斜杠
        g.setColor(PINK);
        g.setStroke(new BasicStroke((float) (44 * scale), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new Line2D.Double(cx - 250 * scale, cy + 190 * scale,
                cx + 250 * scale, cy - 190 * scale));
        // 右上粉爱心
        g.fill(heart(cx + 300 * scale, cy - 290 * scale, 150 * scale));
        // 左上小叶子
        AffineTransform old = g.getTransform();
        g.translate(cx - 310 * scale, cy - 290 * scale);
        g.rotate(Math.toRadians(-35));
        Path2D leaf = new Path2D.Double();
        leaf.moveTo(-90 * scale, 0);
        leaf.quadTo(0, -70 * scale, 90 * scale, 0);
        leaf.quadTo(0, 70 * scale, -90 * scale, 0);
        leaf.closePath();
        g.setColor(LEAF);
        g.fill(leaf);
        g.setColor(Color.WHITE);
        g.setStroke(new BasicStroke((float) (8 * scale)));
        g.draw(new Line2D.Double(-85 * scale, 0, 85 * scale, 0));
        g.setTransform(old);
    }

    static BufferedImage compose(boolean round) {
        BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        Shape clip = round
                ? new Ellipse2D.Double(0, 0, S, S)
                : new RoundRectangle2D.Double(0, 0, S, S, 220, 220);
        g.setClip(clip);
        g.setPaint(new GradientPaint(0, 0, MINT_TOP, 0, S, MINT_BOTTOM));
        g.fillRect(0, 0, S, S);
        drawForeground(g, 1.0);
        g.dispose();
        return img;
    }

    static BufferedImage foreground() {
        BufferedImage img = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        drawForeground(g, 0.78);
        g.dispose();
        return img;
    }

    static void save(BufferedImage img, File out, int size) throws Exception {
        out.getParentFile().mkdirs();
        BufferedImage scaled = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = scaled.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(img, 0, 0, size, size, null);
        g.dispose();
        ImageIO.write(scaled, "png", out);
        System.out.println("wrote " + out + " " + size);
    }

    public static void main(String[] args) throws Exception {
        String repo = args.length > 0 ? args[0] : ".";
        BufferedImage square = compose(false);
        BufferedImage round = compose(true);
        BufferedImage fg = foreground();
        String[] names = {"ldpi", "mdpi", "hdpi", "xhdpi", "xxhdpi", "xxxhdpi"};
        int[] icons = {36, 48, 72, 96, 144, 192};
        int[] fgs = {81, 108, 162, 216, 324, 432};
        for (int i = 0; i < names.length; i++) {
            File base = new File(repo, "res/mipmap-" + names[i]);
            save(square, new File(base, "ic_launcher.png"), icons[i]);
            save(round, new File(base, "ic_launcher_round.png"), icons[i]);
            // manifest 图标直指 ic_app PNG：避开 anydpi-v26 自适应 xml，
            // 否则文件管理器解析未安装 APK 图标失败、回退通用安卓图标
            save(square, new File(base, "ic_app.png"), icons[i]);
            save(round, new File(base, "ic_app_round.png"), icons[i]);
            save(fg, new File(base, "ic_launcher_fg.png"), fgs[i]);
        }
        if (args.length > 1) save(square, new File(args[1]), 512);
    }
}

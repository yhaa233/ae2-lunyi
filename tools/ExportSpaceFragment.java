package com.dianzhong.lunyi.client;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Bake the in-game tear and its halo into a transparent, inventory-sized sprite. */
public final class ExportSpaceFragment {
    public static void main(String[] args) throws Exception {
        int size = 128, samples = 4;
        var render = new BufferedImage(size*samples,size*samples,BufferedImage.TYPE_INT_ARGB_PRE);
        var g = render.createGraphics();
        g.scale(samples,samples);
        g.translate(size/2-1,size/2+7);
        g.rotate(Math.toRadians(23));
        g.scale(2.15,-2.05);
        g.translate(-4,-144);
        draw(g,PrismMesh.Effect.VEIL);
        draw(g,PrismMesh.Effect.RIFT);
        g.dispose();
        var image = new BufferedImage(size,size,BufferedImage.TYPE_INT_ARGB);
        g = image.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.drawImage(render.getScaledInstance(size,size,java.awt.Image.SCALE_AREA_AVERAGING),0,0,null);
        g.dispose();
        ImageIO.write(image,"png",new File("src/main/resources/assets/ae2_lunyi/textures/item/space_fragment.png"));
    }

    private static void draw(Graphics2D g,PrismMesh.Effect layer) {
        var mesh = layer.build();
        for (int i=0; i<mesh.length; i+=4) {
            var a=mesh[i];
            var d=mesh[i+3];
            var path=new Path2D.Float();
            path.moveTo(a.x(),a.y());
            for (int j=1;j<4;j++) path.lineTo(mesh[i+j].x(),mesh[i+j].y());
            path.closePath();
            Color color=new Color(a.color(),true);
            g.setPaint(a.color()==d.color() ? color : new GradientPaint(a.x(),a.y(),color,
                    d.x(),d.y(),new Color(d.color(),true)));
            g.fill(path);
        }
    }
}

package com.dianzhong.lunyi.client;

import com.dianzhong.lunyi.block.PrismCharge;
import com.dianzhong.lunyi.block.PrismJump;
import com.dianzhong.lunyi.block.PrismMenu;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Inventory;

final class PrismScreen extends AbstractContainerScreen<PrismMenu> {
    private static final int[] RAINBOW = {0xffff93c6,0xffffba98,0xffffedab,0xff92f5d6,0xff84ddff,0xff979eff,0xffe1a1ff};
    private static final String[] STATE = {"offline","waiting","fe","ae","ready","busy"};
    private Button button;
    private Button dismantleButton;
    private long dismantleConfirmUntilMs;

    PrismScreen(PrismMenu menu, Inventory inventory, Component title) {
        super(menu,inventory,title);
        imageWidth = 260;
        imageHeight = 200;
    }

    private static Component text(String key,Object... args) {
        return Component.translatable("gui.ae2_lunyi.prism."+key,args);
    }

    @Override protected void init() {
        super.init();
        button = addRenderableWidget(new Button(leftPos+15,topPos+133,230,26,text("launch"),b -> {
            if (minecraft.gameMode != null)
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId,
                        PrismJump.open(menu.elapsed()) ? PrismMenu.ASCEND : PrismMenu.LAUNCH);
        },supplier -> supplier.get()) {
            @Override protected void renderWidget(GuiGraphics g,int mouseX,int mouseY,float partial) {
                int x = getX(),y = getY();
                g.fill(x,y,x+width,y+height,active ? 0xffa5f5ff : 0xff42466b);
                g.fillGradient(x+1,y+1,x+width-1,y+height-1,active ?
                        (isHoveredOrFocused()?0xff7e76da:0xff5652b4):0xff272947,active ? 0xff323079:0xff1d203d);
                g.drawCenteredString(font,getMessage(),x+width/2,y+9,active ? 0xffffffff : 0xffa3a9c9);
            }
        });
        dismantleButton = addRenderableWidget(new Button(leftPos+15,topPos+165,230,22,text("dismantle"),b -> {
            if (minecraft == null || minecraft.gameMode == null) return;
            if (!menu.aeOnline() || menu.elapsed() >= 0) {
                dismantleConfirmUntilMs = 0L;
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, PrismMenu.DISMANTLE);
                return;
            }
            long now = Util.getMillis();
            if (now < dismantleConfirmUntilMs) {
                dismantleConfirmUntilMs = 0L;
                minecraft.gameMode.handleInventoryButtonClick(menu.containerId, PrismMenu.DISMANTLE);
            } else {
                dismantleConfirmUntilMs = now + 5000L;
            }
        },supplier -> supplier.get()) {
            @Override protected void renderWidget(GuiGraphics g,int mouseX,int mouseY,float partial) {
                int x = getX(),y = getY();
                boolean canDismantle = menu.aeOnline() && menu.elapsed() < 0;
                boolean confirming = canDismantle && Util.getMillis() < dismantleConfirmUntilMs;
                int border = !canDismantle ? 0xff6e3b46 : confirming ? 0xffff6678 : (isHoveredOrFocused() ? 0xffff9e9e : 0xff9b4d5a);
                int top = !canDismantle ? 0xff2c1a24 : confirming ? 0xff8c2230 : (isHoveredOrFocused() ? 0xff662432 : 0xff441c28);
                int bot = !canDismantle ? 0xff1e131b : confirming ? 0xff5a1520 : 0xff2b1420;
                int textCol = !canDismantle ? 0xffc68894 : confirming ? 0xffffeef0 : 0xffffd2d8;
                g.fill(x,y,x+width,y+height,border);
                g.fillGradient(x+1,y+1,x+width-1,y+height-1,top,bot);
                g.drawCenteredString(font,getMessage(),x+width/2,y+7,textCol);
            }
        });
    }

    private static int tint(double t) {
        double f = Math.clamp(t,0,1)*6;
        int k = Math.min(5,(int)f);
        return net.minecraft.util.FastColor.ARGB32.lerp((float)(f-k),RAINBOW[k],RAINBOW[k+1]);
    }

    private static String units(long n) {
        if (n < 1000) return Long.toString(n);
        int i = 0;
        double v = n;
        while (v >= 1000 && i < 4) { v /= 1000; i++; }
        return String.format(Locale.ROOT,"%.2f%c",v," kMGT".charAt(i));
    }

    private static void star(GuiGraphics g, int x, int y, int r, int color) {
        g.fill(x-r,y,x+r+1,y+1,color);
        g.fill(x,y-r,x+1,y+r+1,color);
        if (r >= 4) g.fill(x-1,y-1,x+2,y+2,color);
    }

    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        int x = leftPos,y = topPos;
        int t = menu.elapsed();
        boolean open = PrismJump.open(t);
        long cost = menu.cost(), stored = Math.min(cost,menu.stored());
        boolean ready = cost > 0 && stored >= cost && t < 0;
        button.active = ready || open;
        button.setMessage(open ? text("ascend",(PrismJump.CLOSE-t+19)/20) : t >= 0 ?
                (t < PrismJump.OPEN ? text("opening",(PrismJump.OPEN-t+19)/20) : text("closing")) : text("launch"));
        boolean canDismantle = menu.aeOnline() && t < 0;
        boolean confirming = canDismantle && Util.getMillis() < dismantleConfirmUntilMs;
        dismantleButton.setMessage(t >= 0 ? text("dismantle_busy")
                : !menu.aeOnline() ? text(menu.wireless() ? "dismantle_offline" : "dismantle_unbound")
                : confirming ? text("dismantle_confirm") : text("dismantle"));
        double fraction = cost > 0 ? (double)stored/cost : 0;
        g.fill(x-2,y-2,x+262,y+202,0xff0c0d21);
        g.fillGradient(x,y,x+260,y+200,0xff26254d,0xff0e112a);
        for (int i=0;i<260;i++) g.fill(x+i,y,x+i+1,y+2,tint(i/259.));
        star(g,x+18,y+17,5,0xffffe6af);
        g.drawString(font,title,x+31,y+13,0xfff7eeff);
        var link = text(menu.wireless() ? "wireless" : "wired");
        g.drawString(font,link,x+245-font.width(link),y+13,0xff9bdcff);
        g.fill(x+15,y+31,x+245,y+32,0xff49456c);
        int cx=x+48,cy=y+70;
        double phase=((minecraft.level.getGameTime()%240)+partial)*Math.PI/120;
        for (int i=0;i<100;i++) {
            double a = i*Math.PI/50;
            int xx = cx+(int)Math.round(27*Math.sin(a)), yy=cy-(int)Math.round(27*Math.cos(a));
            g.fill(xx,yy,xx+2,yy+2,i/100.<fraction ? tint(i/100.) : 0xff535178);
        }
        for (int i=0;i<5;i++) {
            double a = phase+i*Math.PI*.4;
            star(g,cx+(int)(17*Math.cos(a)),cy+(int)(17*Math.sin(a)),2,RAINBOW[i+1]);
        }
        star(g,cx,cy,8,0xffffffff);
        var status = text(STATE[Mth.clamp(menu.status(),0,STATE.length-1)]);
        g.drawString(font,status,x+91,y+47,ready?0xff95f2ce:0xffd3c5ff);
        String percent = String.format(Locale.ROOT,"%.1f%%",Math.floor(fraction*1000)/10);
        g.drawString(font,percent,x+245-font.width(percent),y+47,0xffffffff);
        g.drawString(font,units(stored)+" / "+units(cost)+" FE",x+91,y+69,0xffffffff);
        g.fill(x+91,y+87,x+245,y+94,0xff101027);
        for (int i=0;i<(int)(154*fraction);i++) g.fill(x+91+i,y+87,x+92+i,y+94,tint(i/153.));
        g.drawCenteredString(font,text(open ? "walk" : menu.status() == PrismCharge.OFFLINE ?
                (menu.wireless() ? "check" : "pair") : "priority"),x+130,y+112,0xffb5bddc);
    }

    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {}

    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        super.render(g,mx,my,partial);
        if (isHovering(90,64,156,34,mx,my)) {
            g.renderTooltip(font,Component.literal(menu.stored()+" / "+menu.cost()+" FE"),mx,my);
        } else if (isHovering(15,165,230,22,mx,my)) {
            List<Component> tip;
            if (menu.elapsed() >= 0) {
                tip = List.of(Component.translatable("message.ae2_lunyi.prism.dismantle_busy").withStyle(ChatFormatting.RED));
            } else if (!menu.aeOnline()) {
                tip = List.of(
                        Component.translatable(menu.wireless()
                                ? "message.ae2_lunyi.prism.dismantle_ae_offline"
                                : "message.ae2_lunyi.prism.dismantle_no_ae").withStyle(ChatFormatting.RED),
                        text("pair").copy().withStyle(ChatFormatting.GRAY));
            } else {
                tip = List.of(
                        text("dismantle_tip_1").copy().withStyle(ChatFormatting.GOLD),
                        text("dismantle_tip_2").copy().withStyle(ChatFormatting.GRAY));
            }
            g.renderTooltip(font,tip,Optional.empty(),mx,my);
        }
    }
}

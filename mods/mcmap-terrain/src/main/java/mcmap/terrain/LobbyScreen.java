package mcmap.terrain;

import java.util.List;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;
import static mcmap.terrain.LobbyPanel.Action.*;

@Mod.EventBusSubscriber(modid="mcmap_terrain",value=Dist.CLIENT,bus=Mod.EventBusSubscriber.Bus.MOD)
public final class LobbyScreen extends Screen {
    static final KeyMapping KEY = new KeyMapping("对局菜单",GLFW.GLFW_KEY_J,"BattleMC");
    @SubscribeEvent public static void register(RegisterKeyMappingsEvent event) { event.register(KEY); }
    private LobbyPanel.State state;
    private boolean rooms, confirm, choosing;
    private static final List<String> CLASSIC = List.of("城市 A 区","城市 B 区","城市 C 区","城市 D 区",
        "城市 E 区","城市 F 区","潮汐庭院","赤沙驿站","霓虹货港","霜天巨树","冬日集市");
    private static final List<String> TABS = List.of("经典 · 节日","A 北岸","B 西区","C 中央","D 东港","E 南城",
        "F 空港","G 西郊","H 沙海","J 群岛","K 雪山");
    private String preview="1";
    private int tab;

    private void openMaps() {
        choosing=true;
        var d=District.find(state.map().split(" ")[0]);
        preview=d==null ? Integer.toString(Math.max(1,CLASSIC.indexOf(state.map())+1)) : d.code();
        tab=d==null ? 0 : " ABCDEFGHJK".indexOf(d.code().charAt(0));
    }

    private void tile(int x,int y,int width,int height,String label,boolean highlight,Runnable click) {
        addRenderableWidget(Button.builder(Component.literal((highlight?"§b":"")+label),v->click.run())
            .bounds(left+x,top+y,width,height).build());
    }

    private void picker() {
        for (int i=0;i<TABS.size();i++) {
            int index=i;
            tile(5+i%6*52,5+i/6*19,51,18,TABS.get(i),tab==i,()->{
                tab=index;
                preview=tab==0?"1":TABS.get(tab).substring(0,1)+"01";
                rebuildWidgets();
            });
        }
        tile(265,24,51,18,"返回",false,()->{choosing=false;rebuildWidgets();});
        if (tab==0) {
            for (int i=0;i<CLASSIC.size();i++) option(i,Integer.toString(i+1),CLASSIC.get(i));
        } else {
            int i=0;
            for (var d:District.ALL) if (d.code().charAt(0)==TABS.get(tab).charAt(0)) option(i++,d.code(),d.label());
        }
        button(184,208,128,"确认选用",state.manager()&&!state.active()&&!state.busy()&&!state.pending(),()->{
            choosing=false;
            send(DISTRICT,preview);
            rebuildWidgets();
        });
    }

    private void option(int i,String id,String label) {
        tile(5+i%2*88,48+i/2*20,87,19,label,id.equals(preview),()->{preview=id;rebuildWidgets();});
    }

    private void renderPicker(GuiGraphics g) {
        g.fill(left,top,left+320,top+234,0xfa101f2d);
        var d=District.find(preview);
        int n=d==null?Integer.parseInt(preview):0;
        String title=d==null?CLASSIC.get(n-1):d.label();
        int size=n<=6?384:160;
        int w=d==null?size:d.east()-d.x()+1, h=d==null?size:d.south()-d.z()+1;
        var image=net.minecraft.resources.ResourceLocation.tryBuild("mcmap_terrain",
            "textures/maps/"+preview.toLowerCase(java.util.Locale.ROOT)+".png");
        g.blit(image,left+184,top+48,0,0,128,128,128,128);
        g.drawCenteredString(font,title,left+248,top+181,0x74efd8);
        g.drawCenteredString(font,w+" × "+h+" 格   北 ↑",left+248,top+194,0xc6dae8);
    }
    private String notice = "";
    private String guest = "";
    private EditBox name;
    private int ticks, expire=100;
    private int left, top;

    private LobbyScreen(LobbyPanel.State state) {
        super(Component.literal("BattleMC"));
        this.state=state;
        notice=state.notice();
        if (state.picker()) openMaps();
    }

    static void send(LobbyPanel.Action action,String name) {
        ArenaNetwork.CHANNEL.sendToServer(new LobbyPanel.Request(action,name));
    }

    static void accept(LobbyPanel.State next) {
        var mc=Minecraft.getInstance();
        if (mc.player==null) return;
        if (next.open()) mc.setScreen(new LobbyScreen(next));
        else if (mc.screen instanceof LobbyScreen screen) {
            if (!screen.state.active() && next.active() && !screen.rooms) {
                screen.onClose();
                return;
            }
            boolean changed=!screen.state.equals(next);
            if (screen.state.active()!=next.active() || screen.state.pending()!=next.pending()) screen.confirm=false;
            screen.state=next;
            if (!next.notice().isEmpty()) { screen.notice=next.notice(); screen.expire=screen.ticks+100; }
            else if (screen.state.phase().equals("已就绪") && screen.notice.startsWith("准备地图")) screen.notice="";
            if (changed && !screen.rooms) screen.rebuildWidgets();
        }
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public void tick() {
        if (++ticks%15==0) send(REFRESH,"");

        if (!rooms && ticks>=expire) notice="";
        if (name!=null) name.tick();
    }

    private void button(int x,int y,int w,String text,boolean enabled,Runnable action) {
        var b=addRenderableWidget(Button.builder(Component.literal(text),v->action.run())
            .bounds(left+x,top+y,w,20).build());
        b.active=enabled;
    }

    @Override protected void init() {
        left=(width-296)/2;
        top=(height-222)/2;
        name=null;
        if (choosing) { left=(width-320)/2; top=(height-234)/2; picker(); return; }
        button(244,6,44,"关闭",true,this::onClose);

        if (rooms) {
            name=addRenderableWidget(new EditBox(font,left+11,top+44,130,18,Component.literal("好友游戏名")));
            name.setMaxLength(16);
            name.setHint(Component.literal("好友游戏名"));
            name.setValue(guest);
            name.setResponder(value->guest=value);
            button(148,43,68,"邀请",true,()->send(INVITE,guest));
            button(220,43,68,"移除",true,()->send(REMOVE,guest));
            button(8,69,112,"开放房间 25566",true,()->send(PUBLISH,""));
            button(124,69,78,"查看端口",true,()->send(PORTS,""));
            button(206,69,82,confirm ? "确认移出全部" : "锁房清人",true,()->{
                if (confirm) { send(LOCK,""); confirm=false; } else confirm=true;
                rebuildWidgets();
            });
            button(8,194,280,"返回对局菜单",true,()->{rooms=confirm=false;notice="";rebuildWidgets();});
            return;
        }
        boolean edit=state.manager() && !state.active() && !state.busy() && !state.pending();
        button(8,36,94,"模式 · "+state.mode(),edit,()->send(MODE,""));
        button(106,36,182,"选图 · "+font.plainSubstrByWidth(state.map(),130),edit,()->{
            openMaps();
            rebuildWidgets();
        });
        boolean soloMatch=state.mode().equals("死亡竞赛");
        var teams=List.of(RED,YELLOW,BLUE,GREEN);
        if (soloMatch) button(8,61,280,"个人混战 · 无需选队 · 每次击杀自动换枪",false,()->{});
        else for (int i=0;i<4;i++) {
            var action=teams.get(i);
            button(8+i*71,61,67,List.of("§c红队","§e黄队","§9蓝队","§a绿队").get(i),
                !state.active(),()->send(action,""));
        }
        if (state.active() || state.pending()) {
            button(8,86,162,confirm ? "确认结束" : state.pending() ? "取消自动开局" : "结束对局并回大厅",
                state.manager(),()->{
                    if (confirm) { send(STOP,""); confirm=false; } else confirm=true;
                    rebuildWidgets();
                });
            button(174,86,114,"重新投放",state.active() && state.mode().equals("大逃杀"),()->send(DROP,""));
        } else {
            button(8,86,162,state.busy() ? "正在准备…" : state.solo() ? "开始单人练习" : "开始多人对局",edit,()->send(START,""));
            button(174,86,114,state.phase().equals("请重试") ? "重试加载" : "提前加载地图",edit,()->send(LOAD,""));
        }
        button(8,194,136,"好友联机",state.host(),()->{
            rooms=true; confirm=false; notice=""; rebuildWidgets(); send(PORTS,"");
        });
        button(148,194,140,"返回游戏",true,this::onClose);
    }

    private void line(GuiGraphics g,String s,int y,int color) {
        g.drawString(font,font.plainSubstrByWidth(s,276),left+10,top+y,color,false);
    }

    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float partial) {
        renderBackground(g);
        if (choosing) {
            renderPicker(g);
            super.render(g,mouseX,mouseY,partial);
            return;
        }
        g.fill(left,top,left+296,top+222,0xf0121b26);
        g.fill(left,top,left+296,top+2,0xff48d7c6);
        line(g,rooms ? "BattleMC   /   好友联机" : "BattleMC   /   "+state.phase()+"   ·   "+state.team(),13,0x61e6d1);
        if (rooms) {
            line(g,"先邀请好友，再开放房间。退出存档可关闭端口。",99,0xffffff);
            line(g,"外网联机需自行转发 TCP，语音另需 UDP。",112,0xc5d5df);
        } else {
            line(g,switch(state.mode()) {
                case "爆破" -> "两队攻防 · 到 A 或 B 点持续潜行，激活或解除目标";
                case "死亡竞赛" -> "每击杀一人换一把枪。先达目标或时间结束时击杀最多者胜";
                default -> "空降搜集物资，跟随安全区移动，存活到最后获胜";
            },117,0xffffff);
            line(g,state.active() ? "按 J 可再次打开菜单。房主可以提前结束本局。" :
                state.solo() ? "直接开始即可自动加载。练习中按 J 可结束。" :
                state.mode().equals("死亡竞赛") ? "全员各自作战。阵亡后自动重生。" :
                "所有人先选队，由房主开始。爆破需要两支队伍。",131,0xc5d5df);
            line(g,"开局和回大厅都会清空背包，请提前存放私人物品。",145,0xffce82);
        }
        int y=rooms ? 130 : 160;
        for (var row:font.split(Component.literal(notice),274)) {
            if (y>182) break;
            g.drawString(font,row,left+10,top+y,0x7ae9df,false);
            y+=11;
        }
        super.render(g,mouseX,mouseY,partial);
    }
}

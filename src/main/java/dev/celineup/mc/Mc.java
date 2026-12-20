package dev.celineup.mc;

import dev.celineup.core.NadeType;
import dev.celineup.core.Physics;
import dev.celineup.core.V3;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.client.gui.screens.ChatScreen;
//#if MC >= 1.21.11
import net.minecraft.resources.Identifier;
//#else
import net.minecraft.resources.ResourceLocation;
//#endif

/** Small adapters over Minecraft APIs that move between versions. */
public final class Mc {
    private Mc() { }

    public static Minecraft mc() { return Minecraft.getInstance(); }

    public static V3 v(Vec3 v) { return new V3(v.x, v.y, v.z); }

    /** Where the camera is this frame (after our camera mixin placed it). */
    public static V3 camPos() {
        //#if MC >= 26.2
        return v(Minecraft.getInstance().gameRenderer.mainCamera().position());
        //#elif MC >= 1.21.11
        return v(Minecraft.getInstance().gameRenderer.getMainCamera().position());
        //#else
        return v(Minecraft.getInstance().gameRenderer.getMainCamera().getPosition());
        //#endif
    }

    public static Vec3 vec(V3 v) { return new Vec3(v.x(), v.y(), v.z()); }

    //#if MC >= 1.21.11
    public static Identifier id(String path) { return Identifier.fromNamespaceAndPath("celineup", path); }
    //#else
    public static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("celineup", path); }
    //#endif

    /** The CounterEmber grenade an item stack is, or null. */
    public static NadeType nadeOf(ItemStack s) {
        if (s == null || s.isEmpty()) return null;
        CustomData cd = s.get(DataComponents.CUSTOM_DATA);
        if (cd != null) {
            CompoundTag tag = cd.copyTag();
            String id = tag.getCompound("PublicBukkitValues").flatMap(p -> p.getString("embercore:item_id")).orElse(null);
            NadeType t = NadeType.byItemId(id);
            if (t != null) return t;
            if (id != null) return null; // some other CE item
        }
        Component name = s.get(DataComponents.CUSTOM_NAME);
        return name == null ? null : NadeType.byName(name.getString());
    }

    public static String blockId(Level l, int x, int y, int z) {
        if (l == null || !l.hasChunk(x >> 4, z >> 4)) return null;
        return BuiltInRegistries.BLOCK.getKey(l.getBlockState(new BlockPos(x, y, z)).getBlock()).toString();
    }

    /**
     * Block collision for the trajectory preview, like Level.clip with COLLIDER shapes, except that barriers do not
     * count: on CE grenades fly through them (they only keep players out).
     */
    public static Physics.Collider collider(Level l) {
        return (from, to) -> {
            Vec3 a = vec(from), b = vec(to);
            BlockHitResult h = BlockGetter.<BlockHitResult, Object>traverseBlocks(a, b, null, (ctx, pos) -> {
                BlockState st = l.getBlockState(pos);
                if (st.isAir() || st.is(Blocks.BARRIER)) return null;
                VoxelShape shape = st.getCollisionShape(l, pos, CollisionContext.empty());
                return shape.isEmpty() ? null : shape.clip(a, b, pos);
            }, ctx -> null);
            if (h == null || h.getType() != HitResult.Type.BLOCK) return null;
            Direction d = h.getDirection();
            return new Physics.Hit(v(h.getLocation()), new V3(d.getStepX(), d.getStepY(), d.getStepZ()));
        };
    }

    public static void msg(String text) {
        var p = mc().player;
        if (p != null) say(p, Component.literal("§6[CE点位]§r " + text));
    }

    public static void msg(Component c) {
        var p = mc().player;
        if (p != null) say(p, Component.literal("§6[CE点位]§r ").append(c));
    }

    private static void say(net.minecraft.client.player.LocalPlayer p, Component c) {
        //#if MC >= 26.1
        p.sendSystemMessage(c);
        //#else
        p.displayClientMessage(c, false);
        //#endif
    }

    public static net.minecraft.client.gui.screens.Screen screen() {
        //#if MC >= 26.2
        return mc().gui.screen();
        //#else
        return mc().screen;
        //#endif
    }

    public static void setScreen(net.minecraft.client.gui.screens.Screen screen) {
        //#if MC >= 26.1
        mc().setScreenAndShow(screen);
        //#else
        mc().setScreen(screen);
        //#endif
    }

    /** Opens a folder in the system file manager. */
    public static void openFolder(java.nio.file.Path p) {
        //#if MC >= 26.3
        com.mojang.blaze3d.Blaze3D.openPath(p);
        //#elif MC >= 1.21.11
        net.minecraft.util.Util.getPlatform().openPath(p);
        //#else
        net.minecraft.Util.getPlatform().openPath(p);
        //#endif
    }

    public static void openChat(String text) {
        //#if MC >= 26.1
        mc().setScreenAndShow(new ChatScreen(text, false));
        //#elif MC >= 1.21.9
        mc().setScreen(new ChatScreen(text, false));
        //#else
        mc().setScreen(new ChatScreen(text));
        //#endif
    }

    public static String levelKey(Level l) {
        return l == null ? "" : l.dimension().toString() + "@" + System.identityHashCode(l);
    }
}

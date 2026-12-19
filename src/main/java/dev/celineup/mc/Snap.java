package dev.celineup.mc;

import dev.celineup.core.GridWorld;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.CollisionContext;

/** Block snapshots for work off the client thread (the solver, the aim window). */
final class Snap {
    private Snap() { }

    static GridWorld box(Level level, int x0, int y0, int z0, int x1, int y1, int z1) {
        GridWorld w = new GridWorld(x0, y0, z0, x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1);
        Map<BlockState, Integer> kinds = new HashMap<>();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = x0; x <= x1; x++)
            for (int z = z0; z <= z1; z++) {
                if (!level.hasChunk(x >> 4, z >> 4)) continue;
                for (int y = y0; y <= y1; y++) {
                    pos.set(x, y, z);
                    BlockState st = level.getBlockState(pos);
                    if (st.isAir()) continue;
                    Integer k = kinds.get(st);
                    if (k == null) {
                        List<AABB> boxes = st.getCollisionShape(level, pos, CollisionContext.empty()).toAabbs();
                        boolean barrier = st.is(Blocks.BARRIER);
                        double[][] b = new double[barrier ? 0 : boxes.size()][];
                        if (!barrier) for (int i = 0; i < boxes.size(); i++) {
                            AABB a = boxes.get(i);
                            b[i] = new double[]{a.minX, a.minY, a.minZ, a.maxX, a.maxY, a.maxZ};
                        }
                        GridWorld.Kind kind = new GridWorld.Kind(b, !boxes.isEmpty(), !barrier, st.getBlock().getName().getString());
                        int c = st.getMapColor(level, pos).col;
                        kind.color = c == 0 ? 0x808080 : c;
                        k = w.kind(kind);
                        kinds.put(st, k);
                    }
                    w.set(x, y, z, k);
                }
            }
        return w;
    }
}

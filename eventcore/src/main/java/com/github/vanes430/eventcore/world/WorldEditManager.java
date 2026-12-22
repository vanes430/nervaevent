package com.github.vanes430.eventcore.world;

import com.fastasyncworldedit.core.util.TaskManager;
import com.sk89q.worldedit.EditSession;
import com.sk89q.worldedit.MaxChangedBlocksException;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.bukkit.BukkitAdapter;
import com.sk89q.worldedit.function.pattern.Pattern;
import com.sk89q.worldedit.math.BlockVector3;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.world.block.BlockType;
import com.sk89q.worldedit.world.block.BlockTypes;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;

import java.util.concurrent.CompletableFuture;

/** World editing through FastAsyncWorldEdit (programmatic {@code //set}). */
public final class WorldEditManager {

    /**
     * Fill a cuboid region from corner A to corner B (both inclusive) with a
     * single block — the programmatic equivalent of WorldEdit's
     * {@code //set <block>} (the whole volume between the two coordinates is
     * replaced, not just the outer shell).
     * <p>
     * Runs asynchronously on FAWE's public pool. The returned future completes
     * with the number of changed blocks after the edit queue has been flushed.
     */
    public CompletableFuture<Integer> fillRegion(final Location cornerA,
                                                 final Location cornerB,
                                                 final Material block) {
        if (cornerA == null || cornerB == null) {
            throw new IllegalArgumentException("corners must not be null");
        }
        if (cornerA.getWorld() == null || cornerB.getWorld() == null
                || !cornerA.getWorld().equals(cornerB.getWorld())) {
            throw new IllegalArgumentException("corners must be in the same world");
        }
        if (block == null || !block.isBlock()) {
            throw new IllegalArgumentException("block must be a block material");
        }

        final World world = cornerA.getWorld();
        final int firstX = cornerA.getBlockX();
        final int firstY = cornerA.getBlockY();
        final int firstZ = cornerA.getBlockZ();
        final int secondX = cornerB.getBlockX();
        final int secondY = cornerB.getBlockY();
        final int secondZ = cornerB.getBlockZ();

        return CompletableFuture.supplyAsync(
                () -> fillRegionBlocking(world, firstX, firstY, firstZ,
                        secondX, secondY, secondZ, block),
                TaskManager.taskManager().getPublicForkJoinPool());
    }

    private int fillRegionBlocking(final World world,
                                   final int firstX, final int firstY, final int firstZ,
                                   final int secondX, final int secondY, final int secondZ,
                                   final Material block) {
        BlockType blockType = BlockTypes.get(block.getKey().toString());
        if (blockType == null) {
            throw new IllegalArgumentException("Unknown WorldEdit block: " + block.getKey());
        }

        com.sk89q.worldedit.world.World worldEditWorld = BukkitAdapter.adapt(world);
        try (EditSession editSession = WorldEdit.getInstance().newEditSessionBuilder()
                .world(worldEditWorld)
                .allowedRegionsEverywhere()
                .build()) {
            // CuboidRegion is both a Region and a Set<BlockVector3> (AbstractSet),
            // and BlockState is both BlockStateHolder and Pattern — type both
            // variables explicitly so the //set overloads are unambiguous.
            Region region = new CuboidRegion(worldEditWorld,
                    BlockVector3.at(firstX, firstY, firstZ),
                    BlockVector3.at(secondX, secondY, secondZ));
            Pattern pattern = blockType.getDefaultState();
            return editSession.setBlocks(region, pattern);
        } catch (MaxChangedBlocksException exception) {
            throw new IllegalStateException("Region is too large to fill", exception);
        }
    }
}

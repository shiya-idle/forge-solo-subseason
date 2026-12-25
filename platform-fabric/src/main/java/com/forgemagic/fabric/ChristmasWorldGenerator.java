package com.forgemagic.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class ChristmasWorldGenerator implements ModInitializer {
    public static final String DIMENSION = "fern:forge_christmas_test";
    private static final int SX = 140, SY = 22, SZ = 103, BUILD_OFFSET_X = 200, BUILD_OFFSET_Z = 0, GROUND = SY - 1, BATCH = 160;
    private static Path marker(ServerLevel level) { return level.getServer().getWorldPath(LevelResource.ROOT).resolve("data/forge-christmas-world-generated.properties"); }
    private static BuildJob job;

    @Override public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(ChristmasWorldGenerator::tick);
        CommandRegistrationCallback.EVENT.register((dispatcher, access, environment) ->
            dispatcher.register(Commands.literal("minemas-world")
                .requires(s -> s.isPlayer() && ForgeSoloFabric.isAdmin((ServerPlayer) s.getEntity()))
                .then(Commands.literal("preview").executes(c -> preview(c.getSource().getPlayerOrException())))
                .then(Commands.literal("generate").then(Commands.literal("confirm")
                    .executes(c -> confirm(c.getSource().getPlayerOrException()))))
                .then(Commands.literal("status").executes(c -> status(c.getSource().getPlayerOrException())))));
    }

    private static boolean rightDimension(ServerPlayer p) {
        return DIMENSION.equals(p.level().dimension().identifier().toString());
    }
    private static int preview(ServerPlayer p) {
        if (!rightDimension(p)) return tell(p, "§cRun this inside " + DIMENSION + ".");
        if (job != null || Files.exists(marker((ServerLevel)p.level()))) return tell(p, "§cA build is running or this world was already generated.");
        List<Place> plan = plan();
        int conflicts = conflicts((ServerLevel)p.level(), plan);
        p.sendSystemMessage(Component.literal("§6MINEMAS WORLD PREVIEW"));
        p.sendSystemMessage(Component.literal("§7Spawn: §f140, 22, 103 §7| build center: §f" + (SX + BUILD_OFFSET_X) + ", " + SY + ", " + (SZ + BUILD_OFFSET_Z) + " §7| blocks: §f" + plan.size()));
        p.sendSystemMessage(Component.literal("§7Occupied/unloaded positions: §f" + conflicts));
        return tell(p, conflicts == 0 ? "§aClear. Run /minemas-world generate confirm." :
            "§cBlocked. Existing structures or unloaded chunks overlap; no changes made.");
    }
    private static int confirm(ServerPlayer p) {
        if (!rightDimension(p)) return tell(p, "§cRun this inside " + DIMENSION + ".");
        if (job != null || Files.exists(marker((ServerLevel)p.level()))) return tell(p, "§cBuild running or generation marker already exists.");
        ServerLevel level = (ServerLevel)p.level();
        List<Place> plan = plan();
        int conflicts = conflicts(level, plan);
        if (conflicts != 0) return tell(p, "§cCancelled: " + conflicts + " occupied/unloaded positions. Nothing changed.");
        job = new BuildJob(level, p.getUUID(), plan);
        return tell(p, "§aQueued " + plan.size() + " blocks. Placement is throttled across server ticks.");
    }
    private static int status(ServerPlayer p) {
        if (job == null) return tell(p, Files.exists(marker((ServerLevel)p.level())) ? "§aChristmas World generation complete." : "§7No generation running.");
        return tell(p, "§eProgress: " + job.index + "/" + job.plan.size() + " blocks.");
    }
    private static int tell(ServerPlayer p, String message) { p.sendSystemMessage(Component.literal(message)); return 1; }

    private static int conflicts(ServerLevel level, List<Place> plan) {
        int count = 0;
        Set<Long> loadedChunks = new HashSet<>();
        for (Place place : plan) {
            long chunkKey = (((long)(place.pos.getX() >> 4)) << 32) ^ ((place.pos.getZ() >> 4) & 0xffffffffL);
            if (loadedChunks.add(chunkKey)) level.getChunkAt(place.pos);
            BlockState current = level.getBlockState(place.pos);
            boolean surface = place.pos.getY() == GROUND;
            boolean replaceable = current.isAir() || current.is(Blocks.SNOW)
                    || (surface && (current.is(Blocks.GRASS_BLOCK) || current.is(Blocks.DIRT)));
            if (!replaceable) count++;
        }
        return count;
    }
    private static void tick(MinecraftServer server) {
        BuildJob current = job;
        if (current == null) return;
        try {
            int stop = Math.min(current.index + BATCH, current.plan.size());
            Set<Long> loadedChunks = new HashSet<>();
            while (current.index < stop) {
                Place place = current.plan.get(current.index++);
                long chunkKey = (((long)(place.pos.getX() >> 4)) << 32) ^ ((place.pos.getZ() >> 4) & 0xffffffffL);
                if (loadedChunks.add(chunkKey)) current.level.getChunkAt(place.pos);
                if (current.level.getBlockState(place.pos).equals(place.state)) continue;
                boolean[] written = {false};
                ChristmasWorldWritePermit.run(() -> written[0] = current.level.setBlock(place.pos, place.state, 3));
                if (!written[0]) throw new IllegalStateException("Block write rejected at " + place.pos);
            }
            if (current.index == current.plan.size()) {
                Path marker = marker(current.level);
                Files.createDirectories(marker.getParent());
                Files.writeString(marker, "dimension=" + DIMENSION + "\nanchor=" + (SX + BUILD_OFFSET_X) + "," + SY + "," + (SZ + BUILD_OFFSET_Z)
                        + "\nblocks=" + current.plan.size() + "\n");
                ServerPlayer owner = server.getPlayerList().getPlayer(current.owner);
                if (owner != null) tell(owner, "§aMINEMAS CHRISTMAS WORLD COMPLETE — " + current.plan.size() + " blocks.");
                job = null;
            }
        } catch (Exception e) {
            ForgeSoloFabric.LOGGER.error("Christmas World generation stopped; completion marker not written.", e);
            ServerPlayer owner = server.getPlayerList().getPlayer(current.owner);
            if (owner != null) tell(owner, "§cBuild stopped on error. Inspect the server log before retrying.");
            job = null;
        }
    }

    private static List<Place> plan() {
        List<Place> out = new ArrayList<>();
        Set<Long> used = new HashSet<>();
        disk(out, used, SX, GROUND, SZ, 15, Blocks.SNOW_BLOCK);
        ring(out, used, SX, GROUND, SZ, 17, Blocks.PACKED_ICE);
        path(out, used, 0, -62, 3); path(out, used, 0, 70, 3);
        path(out, used, 0, 125, 3); path(out, used, 62, 8, 3);
        path(out, used, 62, 43, 3); path(out, used, -62, 8, 3);
        path(out, used, -75, -65, 3); path(out, used, 90, -100, 3);
        tree(out, used, SX, GROUND + 1, SZ, 15);
        hut(out, used, 140, 41, 35, 27, 7, Blocks.SPRUCE_PLANKS, Blocks.BRICKS);
        hut(out, used, 188, 45, 27, 21, 6, Blocks.SPRUCE_PLANKS, Blocks.SNOW_BLOCK);
        hut(out, used, 202, 111, 23, 21, 6, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_LOG);
        hut(out, used, 202, 146, 31, 15, 5, Blocks.SPRUCE_PLANKS, Blocks.BRICKS);
        pond(out, used, 140, GROUND, 173, 21);
        hut(out, used, 78, 111, 25, 19, 6, Blocks.SPRUCE_PLANKS, Blocks.SPRUCE_PLANKS);
        forest(out, used, 65, GROUND, 38);
        hut(out, used, 140, 228, 39, 19, 6, Blocks.SPRUCE_PLANKS, Blocks.SNOW_BLOCK);
        palace(out, used, 230, GROUND, 3);
        // Translate the complete district east of spawn as one unit. This keeps
        // every path and structure together while leaving the spawn area clear.
        for (int i = 0; i < out.size(); i++) {
            Place place = out.get(i);
            out.set(i, new Place(place.pos.offset(BUILD_OFFSET_X, 0, BUILD_OFFSET_Z), place.state));
        }
        return out;
    }
    private static void put(List<Place> out, Set<Long> used, int x, int y, int z, Block b) {
        BlockPos p = new BlockPos(x,y,z); if (used.add(p.asLong())) out.add(new Place(p,b.defaultBlockState()));
    }
    private static void disk(List<Place> o, Set<Long> u, int x, int y, int z, int r, Block b) {
        for(int dx=-r;dx<=r;dx++) for(int dz=-r;dz<=r;dz++) if(dx*dx+dz*dz<=r*r) put(o,u,x+dx,y,z+dz,b);
    }
    private static void ring(List<Place> o, Set<Long> u, int x, int y, int z, int r, Block b) {
        for(int dx=-r;dx<=r;dx++) for(int dz=-r;dz<=r;dz++) {
            int d=dx*dx+dz*dz; if(d<=r*r && d>=(r-1)*(r-1)) put(o,u,x+dx,y,z+dz,b);
        }
    }
    private static void path(List<Place> o, Set<Long> u, int dx, int dz, int width) {
        int n=Math.max(Math.abs(dx),Math.abs(dz)); if(n==0)return;
        for(int i=0;i<=n;i++) {
            int x=dx*i/n,z=dz*i/n;
            for(int w=-width/2;w<=width/2;w++)
                put(o,u,SX+x+(Math.abs(dx)>Math.abs(dz)?0:w),GROUND,SZ+z+(Math.abs(dx)>Math.abs(dz)?w:0),Blocks.PACKED_ICE);
        }
    }
    private static void tree(List<Place> o, Set<Long> u, int x, int y, int z, int h) {
        for(int i=0;i<h;i++)put(o,u,x,y+i,z,Blocks.SPRUCE_LOG);
        for(int i=0;i<h-2;i++){int r=Math.max(1,(h-i)/3);for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++)
            if(Math.abs(dx)+Math.abs(dz)<=r+1)put(o,u,x+dx,y+i+2,z+dz,Blocks.SPRUCE_LEAVES);}
        put(o,u,x,y+h,z,Blocks.GLOWSTONE);
        for(int i=0;i<8;i++){double a=Math.PI*i/4;put(o,u,x+(int)Math.round(Math.cos(a)*5),y+5,z+(int)Math.round(Math.sin(a)*5),i%2==0?Blocks.BRICKS:Blocks.GLOWSTONE);}
    }
    private static void hut(List<Place> o, Set<Long> u, int cx,int cz,int w,int d,int h,Block wall,Block roof) {
        int x0=cx-w/2,z0=cz-d/2;
        for(int x=0;x<w;x++)for(int z=0;z<d;z++){
            put(o,u,x0+x,GROUND,z0+z,Blocks.SPRUCE_PLANKS);
            if(x==0||z==0||x==w-1||z==d-1)for(int y=1;y<=h;y++){
                boolean doorway = z == 0 && x == w / 2 && y <= 2;
                if (doorway) continue;
                boolean corner=(x==0||x==w-1)&&(z==0||z==d-1);
                put(o,u,x0+x,GROUND+y,z0+z,corner?Blocks.SPRUCE_LOG:wall);
            }
        }
        for(int y=2;y<=h-1;y++){put(o,u,cx,GROUND+y,z0,Blocks.GLASS);put(o,u,cx,GROUND+y,z0+d-1,Blocks.GLASS);}
        for(int layer=0;layer<3;layer++){int inset=layer;
            for(int x=inset;x<w-inset;x++)for(int z=inset;z<d-inset;z++)
                put(o,u,x0+x,GROUND+h+1+layer,z0+z,roof);
        }
        put(o,u,cx-w/2+2,GROUND+1,cz,Blocks.LANTERN);put(o,u,cx+w/2-2,GROUND+1,cz,Blocks.LANTERN);
    }
    private static void pond(List<Place> o,Set<Long>u,int x,int y,int z,int r){
        disk(o,u,x,y,z,r,Blocks.PACKED_ICE);ring(o,u,x,y+1,z,r,Blocks.SNOW_BLOCK);
        hut(o,u,x+29,z,15,13,5,Blocks.SPRUCE_PLANKS,Blocks.BRICKS);
    }
    private static void forest(List<Place>o,Set<Long>u,int x,int y,int z){
        for(int i=0;i<13;i++){int tx=x+(i%4)*9-12,tz=z+(i/4)*11-11,h=7+i%4;
            for(int n=0;n<h;n++)put(o,u,tx,y+n+1,tz,Blocks.SPRUCE_LOG);
            for(int layer=0;layer<4;layer++){int r=3-layer/2;for(int dx=-r;dx<=r;dx++)for(int dz=-r;dz<=r;dz++)
                if(Math.abs(dx)+Math.abs(dz)<=r+1)put(o,u,tx+dx,y+h-4+layer,tz+dz,Blocks.SPRUCE_LEAVES);}
        }
    }
    private static void palace(List<Place>o,Set<Long>u,int cx,int y,int cz){
        int w=27,d=21,x0=cx-w/2,z0=cz-d/2;
        for(int x=0;x<w;x++)for(int z=0;z<d;z++){
            put(o,u,x0+x,y,z0+z,Blocks.PACKED_ICE);
            if(x==0||z==0||x==w-1||z==d-1)for(int h=1;h<=9;h++){
                boolean entrance = z == 0 && Math.abs(x - w / 2) <= 1 && h <= 5;
                if (!entrance) put(o,u,x0+x,y+h,z0+z,(x==0||x==w-1)&&(z==0||z==d-1)?Blocks.BLUE_ICE:Blocks.ICE);
            }
        }
        for(int layer=0;layer<7;layer++){int in=layer+1;
            for(int x=in;x<w-in;x++){put(o,u,x0+x,y+10+layer,z0+in,Blocks.PACKED_ICE);put(o,u,x0+x,y+10+layer,z0+d-1-in,Blocks.PACKED_ICE);}
            for(int z=in;z<d-in;z++){put(o,u,x0+in,y+10+layer,z0+z,Blocks.PACKED_ICE);put(o,u,x0+w-1-in,y+10+layer,z0+z,Blocks.PACKED_ICE);}
        }
        
        put(o,u,cx,y+11,cz,Blocks.SEA_LANTERN);
        for(int dx=-14;dx<=14;dx+=7){put(o,u,cx+dx,y+1,cz-13,Blocks.SEA_LANTERN);put(o,u,cx+dx,y+1,cz+13,Blocks.SEA_LANTERN);}
        disk(o,u,cx,y,cz-19,8,Blocks.SNOW_BLOCK);
    }
    private record Place(BlockPos pos, BlockState state) { }
    private static final class BuildJob {
        final ServerLevel level; final UUID owner; final List<Place> plan; int index;
        BuildJob(ServerLevel l,UUID o,List<Place>p){level=l;owner=o;plan=p;}
    }
}

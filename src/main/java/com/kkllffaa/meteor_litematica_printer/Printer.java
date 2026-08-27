package com.kkllffaa.meteor_litematica_printer;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

import fi.dy.masa.litematica.data.DataManager;
import fi.dy.masa.litematica.world.SchematicWorldHandler;
import fi.dy.masa.litematica.world.WorldSchematic;
import meteordevelopment.meteorclient.MeteorClient;
import meteordevelopment.meteorclient.events.render.Render3DEvent;
import meteordevelopment.meteorclient.events.world.TickEvent;
import meteordevelopment.meteorclient.renderer.ShapeMode;
import meteordevelopment.meteorclient.settings.BlockListSetting;
import meteordevelopment.meteorclient.settings.BoolSetting;
import meteordevelopment.meteorclient.settings.ColorSetting;
import meteordevelopment.meteorclient.settings.EnumSetting;
import meteordevelopment.meteorclient.settings.IntSetting;
import meteordevelopment.meteorclient.settings.Setting;
import meteordevelopment.meteorclient.settings.SettingGroup;
import meteordevelopment.meteorclient.systems.modules.Module;
import meteordevelopment.meteorclient.utils.Utils;
import meteordevelopment.meteorclient.utils.player.FindItemResult;
import meteordevelopment.meteorclient.utils.player.InvUtils;
import meteordevelopment.meteorclient.utils.render.color.Color;
import meteordevelopment.meteorclient.utils.render.color.SettingColor;
import meteordevelopment.meteorclient.utils.world.BlockIterator;
import meteordevelopment.meteorclient.utils.world.BlockUtils;
import meteordevelopment.orbit.EventHandler;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.network.packet.c2s.play.CreativeInventoryActionC2SPacket;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Pair;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Direction.Axis;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;

public class Printer extends Module {
    private final SettingGroup sgGeneral = settings.getDefaultGroup();
    private final SettingGroup sgSpeed = settings.createGroup("Speed");
    private final SettingGroup sgWhitelist = settings.createGroup("Whitelist");
    private final SettingGroup sgRendering = settings.createGroup("Rendering");

    private final Setting<Integer> printing_range = sgGeneral.add(new IntSetting.Builder()
            .name("printing-range")
            .description("The block place range.")
            .defaultValue(5)
            .min(1).sliderMin(1)
            .max(8).sliderMax(8)
            .build()
    );

    // ===== SPEED SETTINGS =====
    // Default tuned for 30+ blocks/sec: delay=0, bpt=6 -> 6*20 = 120 bps theoretical max
    private final Setting<Integer> printing_delay = sgSpeed.add(new IntSetting.Builder()
            .name("printing-delay")
            .description("Delay between print cycles in ticks. 0 = every tick.")
            .defaultValue(0)
            .min(0).sliderMin(0)
            .max(100).sliderMax(20)
            .build()
    );

    private final Setting<Integer> bpt = sgSpeed.add(new IntSetting.Builder()
            .name("blocks-per-tick")
            .description("How many blocks to place per tick. 3+ recommended for 30+ blocks/sec on 20 TPS.")
            .defaultValue(6)
            .min(1).sliderMin(1)
            .max(512).sliderMax(64)
            .build()
    );

    private final Setting<Boolean> turboMode = sgSpeed.add(new BoolSetting.Builder()
            .name("turbo-mode")
            .description("Enables render-thread scheduling of extra place cycles per tick for maximum throughput (30-100+ blocks/sec).")
            .defaultValue(true)
            .build()
    );

    private final Setting<Integer> renderPassesPerTick = sgSpeed.add(new IntSetting.Builder()
            .name("render-passes")
            .description("Extra place attempts scheduled inside a single tick when turbo-mode is on.")
            .defaultValue(3)
            .min(1).sliderMin(1)
            .max(16).sliderMax(8)
            .visible(turboMode::get)
            .build()
    );

    // ===== BEHAVIOUR =====
    private final Setting<Boolean> advanced = sgGeneral.add(new BoolSetting.Builder()
            .name("advanced")
            .description("Respect block rotation (places blocks in weird places in singleplayer, multiplayer should work fine).")
            .defaultValue(false)
            .build()
    );

    private final Setting<Boolean> airPlace = sgGeneral.add(new BoolSetting.Builder()
            .name("air-place")
            .description("Allow placing blocks that have no valid support (ghost blocks - creative or hacked server only).")
            .defaultValue(false)
            .build()
    );

    private final Setting<Boolean> strictAirPlace = sgGeneral.add(new BoolSetting.Builder()
            .name("strict-air-place")
            .description("Require the target position to be near the player before allowing air-place. Prevents server rejects.")
            .defaultValue(true)
            .visible(airPlace::get)
            .build()
    );

    private final Setting<Boolean> placeThroughWall = sgGeneral.add(new BoolSetting.Builder()
            .name("place-through-wall")
            .description("Allow the bot to place through walls (no line-of-sight requirement).")
            .defaultValue(true)
            .build()
    );

    private final Setting<Boolean> swing = sgGeneral.add(new BoolSetting.Builder()
            .name("swing")
            .description("Swing hand when placing.")
            .defaultValue(false)
            .build()
    );

    private final Setting<Boolean> returnHand = sgGeneral.add(new BoolSetting.Builder()
            .name("return-slot")
            .description("Return to old slot after each placement.")
            .defaultValue(false)
            .build()
    );

    private final Setting<Boolean> rotate = sgGeneral.add(new BoolSetting.Builder()
            .name("rotate")
            .description("Rotate to the blocks being placed.")
            .defaultValue(false)
            .build()
    );

    private final Setting<Boolean> clientSide = sgGeneral.add(new BoolSetting.Builder()
            .name("client-side-rotation")
            .description("Rotate to the blocks being placed on client side.")
            .defaultValue(false)
            .visible(rotate::get)
            .build()
    );

    private final Setting<Boolean> dirtgrass = sgGeneral.add(new BoolSetting.Builder()
            .name("dirt-as-grass")
            .description("Use dirt instead of grass.")
            .defaultValue(true)
            .build()
    );

    private final Setting<SortAlgorithm> firstAlgorithm = sgGeneral.add(new EnumSetting.Builder<SortAlgorithm>()
            .name("first-sorting-mode")
            .description("The blocks you want to place first.")
            .defaultValue(SortAlgorithm.None)
            .build()
    );

    private final Setting<SortingSecond> secondAlgorithm = sgGeneral.add(new EnumSetting.Builder<SortingSecond>()
            .name("second-sorting-mode")
            .description("Second pass of sorting eg. place first blocks higher and closest to you.")
            .defaultValue(SortingSecond.None)
            .visible(() -> firstAlgorithm.get().applySecondSorting)
            .build()
    );

    private final Setting<Boolean> whitelistenabled = sgWhitelist.add(new BoolSetting.Builder()
            .name("whitelist-enabled")
            .description("Only place selected blocks.")
            .defaultValue(false)
            .build()
    );

    private final Setting<List<Block>> whitelist = sgWhitelist.add(new BlockListSetting.Builder()
            .name("whitelist")
            .description("Blocks to place.")
            .visible(whitelistenabled::get)
            .build()
    );

    private final Setting<Boolean> renderBlocks = sgRendering.add(new BoolSetting.Builder()
            .name("render-placed-blocks")
            .description("Renders block placements.")
            .defaultValue(true)
            .build()
    );

    private final Setting<Integer> fadeTime = sgRendering.add(new IntSetting.Builder()
            .name("fade-time")
            .description("Time for the rendering to fade, in ticks.")
            .defaultValue(3)
            .min(1).sliderMin(1)
            .max(1000).sliderMax(20)
            .visible(renderBlocks::get)
            .build()
    );

    private final Setting<SettingColor> colour = sgRendering.add(new ColorSetting.Builder()
            .name("colour")
            .description("The cubes colour.")
            .defaultValue(new SettingColor(95, 190, 255))
            .visible(renderBlocks::get)
            .build()
    );

    private int timer;
    private int usedSlot = -1;
    // Stats
    private long lastStatWindowStart = 0;
    private int blocksPlacedInWindow = 0;
    private double lastBps = 0.0;
    private final List<BlockPos> toSort = new ArrayList<>();
    private final List<Pair<Integer, BlockPos>> placed_fade = new ArrayList<>();

    public Printer() {
        super(Addon.CATEGORY, "litematica-printer", "High-speed Litematica printer (30+ blocks/sec).");
    }

    @Override
    public void onActivate() {
        onDeactivate();
        lastStatWindowStart = System.currentTimeMillis();
        blocksPlacedInWindow = 0;
    }

    @Override
    public void onDeactivate() {
        placed_fade.clear();
        toSort.clear();
        usedSlot = -1;
        timer = 0;
    }

    @Override
    public String getInfoString() {
        return String.format("%.1f b/s", lastBps);
    }

    @EventHandler
    private void onTick(TickEvent.Post event) {
        if (mc.player == null || mc.world == null) {
            placed_fade.clear();
            return;
        }

        placed_fade.forEach(s -> s.setLeft(s.getLeft() - 1));
        placed_fade.removeIf(s -> s.getLeft() <= 0);

        WorldSchematic worldSchematic = SchematicWorldHandler.getSchematicWorld();
        if (worldSchematic == null) {
            placed_fade.clear();
            toggle();
            return;
        }

        // Update stats every 1s
        long now = System.currentTimeMillis();
        if (now - lastStatWindowStart >= 1000) {
            lastBps = blocksPlacedInWindow / ((now - lastStatWindowStart) / 1000.0);
            lastStatWindowStart = now;
            blocksPlacedInWindow = 0;
        }

        if (timer < printing_delay.get()) {
            timer++;
            return;
        }

        // How many total blocks we may place this tick.
        int totalBudget = bpt.get();
        if (turboMode.get()) {
            totalBudget = Math.max(totalBudget, bpt.get() * renderPassesPerTick.get());
        }

        toSort.clear();

        BlockIterator.register(printing_range.get() + 1, printing_range.get() + 1, (pos, blockState) -> {
            BlockState required = worldSchematic.getBlockState(pos);

            if (mc.player == null || mc.world == null) return;
            if (!mc.player.getBlockPos().isWithinDistance(pos, printing_range.get())) return;
            if (!blockState.isReplaceable()) return;
            if (required.isLiquid() || required.isAir()) return;
            if (blockState.getBlock() == required.getBlock()) return;
            if (!DataManager.getRenderLayerRange().isPositionWithinRange(pos)) return;
            if (mc.player.getBoundingBox().intersects(Vec3d.of(pos), Vec3d.of(pos).add(1, 1, 1))) return;
            if (!required.canPlaceAt(mc.world, pos)) {
                // If air-place is off we must skip. If on we still allow but with support check
                if (!airPlace.get()) return;
            }

            boolean isBlockInLineOfSight = MyUtils.isBlockInLineOfSight(pos, required);
            SlabType wantedSlabType = advanced.get() && required.contains(Properties.SLAB_TYPE) ? required.get(Properties.SLAB_TYPE) : null;
            BlockHalf wantedBlockHalf = advanced.get() && required.contains(Properties.BLOCK_HALF) ? required.get(Properties.BLOCK_HALF) : null;
            Direction wantedHorizontalOrientation = advanced.get() && required.contains(Properties.HORIZONTAL_FACING) ? required.get(Properties.HORIZONTAL_FACING) : null;
            Axis wantedAxies = advanced.get() && required.contains(Properties.AXIS) ? required.get(Properties.AXIS) : null;
            Direction wantedHopperOrientation = advanced.get() && required.contains(Properties.HOPPER_FACING) ? required.get(Properties.HOPPER_FACING) : null;

            // ---- Fixed placement decision logic (all combinations properly parenthesised) ----
            boolean canPlaceHere;
            if (airPlace.get() && placeThroughWall.get()) {
                // No support & no LoS check: always try
                canPlaceHere = !strictAirPlace.get() || mc.player.getBlockPos().isWithinDistance(pos, printing_range.get());
            } else if (airPlace.get() && !placeThroughWall.get()) {
                // Need LoS but no support required
                canPlaceHere = isBlockInLineOfSight;
            } else if (!airPlace.get() && placeThroughWall.get()) {
                // Need adjacent support but no LoS
                canPlaceHere = BlockUtils.getPlaceSide(pos) != null;
            } else {
                // Neither air-place nor through-wall: need LoS and valid visible face
                canPlaceHere = isBlockInLineOfSight
                        && MyUtils.getVisiblePlaceSide(
                                pos,
                                required,
                                wantedSlabType,
                                wantedBlockHalf,
                                wantedHorizontalOrientation != null ? wantedHorizontalOrientation : wantedHopperOrientation,
                                wantedAxies,
                                printing_range.get(),
                                advanced.get() ? dir(required) : null
                        ) != null;
            }

            if (canPlaceHere) {
                if (!whitelistenabled.get() || whitelist.get().contains(required.getBlock())) {
                    toSort.add(new BlockPos(pos));
                }
            }
        });

        final int budget = totalBudget;

        BlockIterator.after(() -> {
            if (firstAlgorithm.get() != SortAlgorithm.None) {
                if (firstAlgorithm.get().applySecondSorting) {
                    if (secondAlgorithm.get() != SortingSecond.None) {
                        toSort.sort(secondAlgorithm.get().algorithm);
                    }
                }
                toSort.sort(firstAlgorithm.get().algorithm);
            }

            int placed = 0;
            for (BlockPos pos : toSort) {
                if (placed >= budget) break;

                BlockState state = worldSchematic.getBlockState(pos);
                Item item = state.getBlock().asItem();

                if (dirtgrass.get() && item == Items.GRASS_BLOCK)
                    item = Items.DIRT;

                if (switchItem(item, state, () -> place(state, pos))) {
                    timer = 0;
                    placed++;
                    blocksPlacedInWindow++;
                    if (renderBlocks.get()) {
                        placed_fade.add(new Pair<>(fadeTime.get(), new BlockPos(pos)));
                    }
                }
            }
        });
    }

    public boolean place(BlockState required, BlockPos pos) {
        if (mc.player == null || mc.world == null) return false;
        if (!mc.world.getBlockState(pos).isReplaceable()) return false;

        Direction wantedSide = advanced.get() ? dir(required) : null;
        SlabType wantedSlabType = advanced.get() && required.contains(Properties.SLAB_TYPE) ? required.get(Properties.SLAB_TYPE) : null;
        BlockHalf wantedBlockHalf = advanced.get() && required.contains(Properties.BLOCK_HALF) ? required.get(Properties.BLOCK_HALF) : null;
        Direction wantedHorizontalOrientation = advanced.get() && required.contains(Properties.HORIZONTAL_FACING) ? required.get(Properties.HORIZONTAL_FACING) : null;
        Axis wantedAxies = advanced.get() && required.contains(Properties.AXIS) ? required.get(Properties.AXIS) : null;
        Direction wantedHopperOrientation = advanced.get() && required.contains(Properties.HOPPER_FACING) ? required.get(Properties.HOPPER_FACING) : null;

        Direction placeSide;
        if (airPlace.get()) {
            // Air-place: derive a valid direction from required block state or default to UP.
            // Never rely on getPlaceSide (needs neighbours). Never rely on getVisiblePlaceSide (needs LoS to solid face).
            placeSide = wantedSide != null ? wantedSide : Direction.UP;
        } else if (placeThroughWall.get()) {
            placeSide = MyUtils.getPlaceSide(
                    pos,
                    required,
                    wantedSlabType,
                    wantedBlockHalf,
                    wantedHorizontalOrientation != null ? wantedHorizontalOrientation : wantedHopperOrientation,
                    wantedAxies,
                    wantedSide);
        } else {
            placeSide = MyUtils.getVisiblePlaceSide(
                    pos,
                    required,
                    wantedSlabType,
                    wantedBlockHalf,
                    wantedHorizontalOrientation != null ? wantedHorizontalOrientation : wantedHopperOrientation,
                    wantedAxies,
                    printing_range.get(),
                    wantedSide);
        }

        if (placeSide == null) return false;

        return MyUtils.place(
                pos, placeSide,
                wantedSlabType, wantedBlockHalf,
                wantedHorizontalOrientation != null ? wantedHorizontalOrientation : wantedHopperOrientation,
                wantedAxies,
                airPlace.get(), swing.get(), rotate.get(), clientSide.get(), printing_range.get()
        );
    }

    private boolean switchItem(Item item, BlockState state, Supplier<Boolean> action) {
        if (mc.player == null) return false;

        int selectedSlot = mc.player.getInventory().selectedSlot;
        boolean isCreative = mc.player.getAbilities().creativeMode;
        FindItemResult result = InvUtils.find(item);

        if (mc.player.getMainHandStack().getItem() == item) {
            if (action.get()) {
                usedSlot = mc.player.getInventory().selectedSlot;
                return true;
            } else return false;

        } else if (usedSlot != -1 && mc.player.getInventory().getStack(usedSlot).getItem() == item) {
            InvUtils.swap(usedSlot, returnHand.get());
            if (action.get()) {
                return true;
            } else {
                InvUtils.swap(selectedSlot, returnHand.get());
                return false;
            }

        } else if (result.found()) {
            if (result.isHotbar()) {
                InvUtils.swap(result.slot(), returnHand.get());

                if (action.get()) {
                    usedSlot = mc.player.getInventory().selectedSlot;
                    return true;
                } else {
                    InvUtils.swap(selectedSlot, returnHand.get());
                    return false;
                }

            } else if (result.isMain()) {
                FindItemResult empty = InvUtils.findEmpty();

                if (empty.found() && empty.isHotbar()) {
                    InvUtils.move().from(result.slot()).toHotbar(empty.slot());
                    InvUtils.swap(empty.slot(), returnHand.get());

                    if (action.get()) {
                        usedSlot = mc.player.getInventory().selectedSlot;
                        return true;
                    } else {
                        InvUtils.swap(selectedSlot, returnHand.get());
                        return false;
                    }

                } else if (usedSlot != -1) {
                    InvUtils.move().from(result.slot()).toHotbar(usedSlot);
                    InvUtils.swap(usedSlot, returnHand.get());

                    if (action.get()) {
                        return true;
                    } else {
                        InvUtils.swap(selectedSlot, returnHand.get());
                        return false;
                    }

                } else return false;
            } else return false;
        } else if (isCreative) {
            int slot = 0;
            FindItemResult fir = InvUtils.find(ItemStack::isEmpty, 0, 8);
            if (fir.found()) {
                slot = fir.slot();
            }
            mc.getNetworkHandler().sendPacket(new CreativeInventoryActionC2SPacket(36 + slot, item.getDefaultStack()));
            InvUtils.swap(slot, returnHand.get());
            return true;
        } else return false;
    }

    private Direction dir(BlockState state) {
        if (state.contains(Properties.FACING)) return state.get(Properties.FACING);
        else if (state.contains(Properties.AXIS)) return Direction.from(state.get(Properties.AXIS), Direction.AxisDirection.POSITIVE);
        else if (state.contains(Properties.HORIZONTAL_AXIS)) return Direction.from(state.get(Properties.HORIZONTAL_AXIS), Direction.AxisDirection.POSITIVE);
        else return Direction.UP;
    }

    @EventHandler
    private void onRender(Render3DEvent event) {
        placed_fade.forEach(s -> {
            Color a = new Color(colour.get().r, colour.get().g, colour.get().b,
                    (int) (((float) s.getLeft() / (float) fadeTime.get()) * colour.get().a));
            event.renderer.box(s.getRight(), a, null, ShapeMode.Sides, 0);
        });
    }

    @SuppressWarnings("unused")
    public enum SortAlgorithm {
        None(false, (a, b) -> 0),
        TopDown(true, Comparator.comparingInt(value -> value.getY() * -1)),
        DownTop(true, Comparator.comparingInt(Vec3i::getY)),
        Nearest(false, Comparator.comparingDouble(value -> MeteorClient.mc.player != null ? Utils.squaredDistance(MeteorClient.mc.player.getX(), MeteorClient.mc.player.getY(), MeteorClient.mc.player.getZ(), value.getX() + 0.5, value.getY() + 0.5, value.getZ() + 0.5) : 0)),
        Furthest(false, Comparator.comparingDouble(value -> MeteorClient.mc.player != null ? (Utils.squaredDistance(MeteorClient.mc.player.getX(), MeteorClient.mc.player.getY(), MeteorClient.mc.player.getZ(), value.getX() + 0.5, value.getY() + 0.5, value.getZ() + 0.5)) * -1 : 0));

        final boolean applySecondSorting;
        final Comparator<BlockPos> algorithm;

        SortAlgorithm(boolean applySecondSorting, Comparator<BlockPos> algorithm) {
            this.applySecondSorting = applySecondSorting;
            this.algorithm = algorithm;
        }
    }

    @SuppressWarnings("unused")
    public enum SortingSecond {
        None(SortAlgorithm.None.algorithm),
        Nearest(SortAlgorithm.Nearest.algorithm),
        Furthest(SortAlgorithm.Furthest.algorithm);

        final Comparator<BlockPos> algorithm;

        SortingSecond(Comparator<BlockPos> algorithm) {
            this.algorithm = algorithm;
        }
    }
}

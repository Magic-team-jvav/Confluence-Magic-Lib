package org.confluence.lib.common.entity;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import org.confluence.lib.ConfluenceMagicLib;

public class PortalEntity extends Entity {
    private static final EntityDataAccessor<Byte> DATA_COLOR = SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.BYTE);
    private static final EntityDataAccessor<Boolean> DATA_OPEN = SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Direction> DATA_FACING = SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.DIRECTION);
    private static final EntityDataAccessor<Float> DATA_UP_X = SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_UP_Y = SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.FLOAT);
    private static final EntityDataAccessor<Float> DATA_UP_Z = SynchedEntityData.defineId(PortalEntity.class, EntityDataSerializers.FLOAT);

    public static final float PORTAL_WIDTH = 0.6F;
    public static final float PORTAL_HEIGHT = 1.8F;

    private BlockPos anchor = BlockPos.ZERO;

    public PortalEntity(EntityType<?> entityType, Level level) {
        super(entityType, level);
        this.noPhysics = true;
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        builder.define(DATA_COLOR, (byte) Color.ORANGE.ordinal());
        builder.define(DATA_OPEN, true);
        builder.define(DATA_FACING, Direction.NORTH);
        builder.define(DATA_UP_X, 0.0F);
        builder.define(DATA_UP_Y, 1.0F);
        builder.define(DATA_UP_Z, 0.0F);
    }

    public Color getColor() {
        return Color.byId(this.entityData.get(DATA_COLOR));
    }

    public void setColor(Color color) {
        this.entityData.set(DATA_COLOR, (byte) color.ordinal());
    }

    public boolean isOpen() {
        return this.entityData.get(DATA_OPEN);
    }

    public void setOpen(boolean open) {
        this.entityData.set(DATA_OPEN, open);
    }

    public Direction getFacing() {
        return this.entityData.get(DATA_FACING);
    }

    public void setFacing(Direction facing) {
        this.entityData.set(DATA_FACING, facing);
    }

    public Vec3 getNormal() {
        return Vec3.atLowerCornerOf(getFacing().getNormal());
    }

    public Vec3 getUp() {
        Vec3 up = new Vec3(this.entityData.get(DATA_UP_X), this.entityData.get(DATA_UP_Y), this.entityData.get(DATA_UP_Z));
        if (up.lengthSqr() <= 1.0E-6) {
            up = new Vec3(0.0, 1.0, 0.0);
        }
        Vec3 normal = getNormal();
        if (Math.abs(up.dot(normal)) > 0.999) {
            up = normal.y != 0.0 ? new Vec3(0.0, 0.0, 1.0) : new Vec3(0.0, 1.0, 0.0);
        }
        up = up.subtract(normal.scale(up.dot(normal)));
        return up.lengthSqr() > 1.0E-6 ? up.normalize() : new Vec3(0.0, 1.0, 0.0);
    }

    public void setUp(Vec3 up) {
        Vec3 normalized = up.lengthSqr() > 1.0E-6 ? up.normalize() : new Vec3(0.0, 1.0, 0.0);
        this.entityData.set(DATA_UP_X, (float) normalized.x);
        this.entityData.set(DATA_UP_Y, (float) normalized.y);
        this.entityData.set(DATA_UP_Z, (float) normalized.z);
    }

    public BlockPos getAnchor() {
        return anchor;
    }

    /// 把门放在指定方块面上。position 是门面的中心点，后续渲染使用这个中心。
    public void placeOn(BlockPos anchor, Direction facing, Vec3 up, Vec3 position) {
        this.anchor = anchor;
        setFacing(facing);
        setUp(up);
        setPos(position);
        this.xo = position.x;
        this.yo = position.y;
        this.zo = position.z;
        if (facing == Direction.UP || facing == Direction.DOWN) {
            setYRot((float) Math.toDegrees(Math.atan2(-up.x, up.z)));
            setXRot(facing == Direction.UP ? -90.0F : 90.0F);
        } else {
            setYRot(facing.toYRot());
            setXRot(0.0F);
        }
        setOpen(true);
        setDeltaMovement(Vec3.ZERO);
        setNoGravity(true);
    }

    @Override
    public void tick() {
        super.tick();
        setDeltaMovement(Vec3.ZERO);
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean isPushable() {
        return false;
    }

    @Override
    public boolean isAttackable() {
        return false;
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag compound) {
        if (compound.contains("PortalColor")) {
            setColor(Color.byId(compound.getByte("PortalColor")));
        }
        if (compound.contains("Open")) {
            setOpen(compound.getBoolean("Open"));
        }
        Direction facing = Direction.byName(compound.getString("Facing"));
        if (facing != null) {
            setFacing(facing);
        }
        if (compound.contains("UpX") && compound.contains("UpY") && compound.contains("UpZ")) {
            setUp(new Vec3(compound.getFloat("UpX"), compound.getFloat("UpY"), compound.getFloat("UpZ")));
        }
        if (compound.contains("Anchor")) {
            this.anchor = BlockPos.of(compound.getLong("Anchor"));
        }
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag compound) {
        compound.putByte("PortalColor", (byte) getColor().ordinal());
        compound.putBoolean("Open", isOpen());
        compound.putString("Facing", getFacing().getName());
        Vec3 up = getUp();
        compound.putFloat("UpX", (float) up.x);
        compound.putFloat("UpY", (float) up.y);
        compound.putFloat("UpZ", (float) up.z);
        compound.putLong("Anchor", anchor.asLong());
    }

    public enum Color {
        ORANGE(1.0F, 0.45F, 0.0F),
        BLUE(0.1F, 0.45F, 1.0F);

        private final float red;
        private final float green;
        private final float blue;

        Color(float red, float green, float blue) {
            this.red = red;
            this.green = green;
            this.blue = blue;
        }

        public float red() {
            return red;
        }

        public float green() {
            return green;
        }

        public float blue() {
            return blue;
        }

        public static Color byId(int id) {
            Color[] values = values();
            return id >= 0 && id < values.length ? values[id] : ORANGE;
        }
    }

    public static final class Test {
        public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
            if (event.isCanceled() || event.getHand() != InteractionHand.MAIN_HAND) {
                return;
            }
            Player player = event.getEntity();
            if (player.isSpectator()) {
                return;
            }
            Color color = getColor(event.getItemStack());
            if (color == null) {
                return;
            }

            event.setCanceled(true);
            event.setCancellationResult(InteractionResult.SUCCESS);
            Level level = event.getLevel();
            if (level.isClientSide) {
                return;
            }
            if (!(level instanceof ServerLevel serverLevel)) {
                return;
            }

            BlockPos anchor = event.getPos();
            Direction facing = event.getFace();
            if (facing == null) {
                return;
            }

            PortalEntity existing = null;
            PortalEntity atFace = null;
            for (Entity entity : serverLevel.getEntities().getAll()) {
                if (entity instanceof PortalEntity portal) {
                    if (portal.getAnchor().equals(anchor) && portal.getFacing() == facing && portal.getColor() != color) {
                        return;
                    }
                    if (portal.getColor() == color) {
                        if (existing == null) {
                            existing = portal;
                        }
                        if (portal.getAnchor().equals(anchor) && portal.getFacing() == facing) {
                            atFace = portal;
                        }
                    }
                }
            }

            if (atFace != null) {
                atFace.setOpen(!atFace.isOpen());
            } else {
                if (existing != null) {
                    existing.discard();
                }
                PortalEntity portal = new PortalEntity(ConfluenceMagicLib.PORTAL.get(), serverLevel);
                portal.setColor(color);
                Vec3 normal = Vec3.atLowerCornerOf(facing.getNormal());
                Vec3 up = computeUp(player, normal);
                Vec3 position = Vec3.atCenterOf(anchor).add(normal.scale(0.5 + 0.01));
                portal.placeOn(anchor, facing, up, position);
                serverLevel.addFreshEntity(portal);
            }
        }

        private static Color getColor(ItemStack stack) {
            if (stack.is(Items.COPPER_INGOT)) {
                return Color.ORANGE;
            }
            if (stack.is(Items.DIAMOND)) {
                return Color.BLUE;
            }
            return null;
        }

        /// 门绕方块面法线的旋转：
        /// 地面/天花板的门旋转玩家 yRot；其余四个面的门旋转 0（门的 up 固定为世界上方）。
        private static Vec3 computeUp(Player player, Vec3 normal) {
            if (normal.y != 0.0) {
                return player.calculateViewVector(0.0F, player.getYRot());
            }
            return new Vec3(0.0, 1.0, 0.0);
        }
    }
}

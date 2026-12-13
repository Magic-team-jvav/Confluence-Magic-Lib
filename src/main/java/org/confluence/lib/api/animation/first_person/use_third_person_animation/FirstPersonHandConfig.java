package org.confluence.lib.api.animation.first_person.use_third_person_animation;

/// 第一人称手部渲染配置，挂在 {@link org.confluence.lib.api.animation.third_person.AddPlayerGeoModelEvent.Group} 上。
///
/// 启用后，持有对应物品的手会用第三人称玩家 Geo 动画的烘焙骨骼渲染在玩家身体上（世界空间），
/// 第一人称相机在眼睛位置直接看到第三人称姿态，渲染入口见 {@link PlayerGeoFirstPersonHand}。
///
/// @param renderArm 是否渲染手臂本体
/// @param renderItem 是否渲染手持物（挂在 right_item / left_item 骨骼上）
/// @param renderOffHand 是否同时接管另一只手（双持 / 双手持剑时两只手都会出现）
/// @param armFadeStartPitch 低头到该俯角（度）开始虚化手臂
/// @param armFadeEndPitch 低头到该俯角（度）手臂淡化到最低不透明度 {@link #MIN_ARM_ALPHA}
public record FirstPersonHandConfig(
        boolean renderArm,
        boolean renderItem,
        boolean renderOffHand,
        float armFadeStartPitch,
        float armFadeEndPitch
) {
    /// 手臂最低不透明度：低头到底也保留一点，避免完全消失
    public static final float MIN_ARM_ALPHA = 0.2F;

    public static final FirstPersonHandConfig DEFAULT = new FirstPersonHandConfig(true, true, true, 30.0F, 75.0F);

    public FirstPersonHandConfig {
        if (armFadeEndPitch <= armFadeStartPitch) {
            throw new IllegalArgumentException("armFadeEndPitch must be greater than armFadeStartPitch");
        }
    }

    /// 根据当前俯角（度，正值为低头）计算手臂不透明度：1 为完全不透明，最低为 {@link #MIN_ARM_ALPHA}
    public float armAlpha(float pitch) {
        float t = (pitch - armFadeStartPitch) / (armFadeEndPitch - armFadeStartPitch);
        if (t <= 0.0F) return 1.0F;
        if (t >= 1.0F) return MIN_ARM_ALPHA;
        return 1.0F - (1.0F - MIN_ARM_ALPHA) * t;
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private boolean renderArm = true;
        private boolean renderItem = true;
        private boolean renderOffHand = true;
        private float armFadeStartPitch = 30.0F;
        private float armFadeEndPitch = 75.0F;

        private Builder() {}

        public Builder renderArm(boolean renderArm) {
            this.renderArm = renderArm;
            return this;
        }

        public Builder renderItem(boolean renderItem) {
            this.renderItem = renderItem;
            return this;
        }

        public Builder renderOffHand(boolean renderOffHand) {
            this.renderOffHand = renderOffHand;
            return this;
        }

        public Builder armFade(float startPitch, float endPitch) {
            this.armFadeStartPitch = startPitch;
            this.armFadeEndPitch = endPitch;
            return this;
        }

        public FirstPersonHandConfig build() {
            return new FirstPersonHandConfig(renderArm, renderItem, renderOffHand, armFadeStartPitch, armFadeEndPitch);
        }
    }
}

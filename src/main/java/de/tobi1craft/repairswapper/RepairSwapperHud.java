package de.tobi1craft.repairswapper;

import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemStack;

/**
 * Shows the durability of the item being repaired above the offhand slot.
 */
public final class RepairSwapperHud {

    private static final int HOTBAR_HALF_WIDTH = 91;
    private static final int OFFHAND_ITEM_OFFSET = 18; // from the hotbar edge to the offhand item center
    private static final long RAINBOW_CYCLE_MS = 4000L;
    private static final float RAINBOW_HUE_STEP = 0.08F; // hue shift between two characters

    private RepairSwapperHud() {
    }

    public static void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        if (!RepairSwapperConfig.showHud || !RepairSwapperClient.isEnabled()) return;
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        if (player == null || !player.isAlive() || player.isSpectator()) return;
        ItemStack stack = RepairSwapperClient.getRepairingStack(player);
        if (stack.isEmpty() || !stack.isDamageableItem()) return;

        int maxDamage = stack.getMaxDamage();
        if (maxDamage <= 0) return;
        int percent = (int) ((long) (maxDamage - stack.getDamageValue()) * 100L / maxDamage);
        String text = percent + "%";
        int center = graphics.guiWidth() / 2;
        int x = player.getMainArm().getOpposite() == HumanoidArm.LEFT
                ? center - HOTBAR_HALF_WIDTH - OFFHAND_ITEM_OFFSET
                : center + HOTBAR_HALF_WIDTH + OFFHAND_ITEM_OFFSET;
        int y = graphics.guiHeight() - 22 - client.font.lineHeight - 1;
        if (RepairSwapperConfig.rgbHud) drawRainbowText(graphics, client.font, text, x, y);
        else graphics.centeredText(client.font, text, x, y, 0xFF000000 | stack.getBarColor());
    }

    /**
     * Draws the text centered on {@code centerX} with an animated rainbow gradient that flows over time.
     */
    private static void drawRainbowText(GuiGraphicsExtractor graphics, Font font, String text, int centerX, int y) {
        float timeHue = (System.currentTimeMillis() % RAINBOW_CYCLE_MS) / (float) RAINBOW_CYCLE_MS;
        int x = centerX - font.width(text) / 2;
        for (int i = 0; i < text.length(); i++) {
            String character = String.valueOf(text.charAt(i));
            float hue = (timeHue + i * RAINBOW_HUE_STEP) % 1.0F;
            int color = Mth.hsvToArgb(hue, 1.0F, 1.0F, 0xFF);
            graphics.text(font, character, x, y, color);
            x += font.width(character);
        }
    }
}

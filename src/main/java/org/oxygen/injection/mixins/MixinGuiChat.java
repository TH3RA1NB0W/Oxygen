package org.oxygen.injection.mixins;

import org.oxygen.Oxygen;
import org.oxygen.graphics.compose.VirtualCanvas;
import org.oxygen.graphics.render2d.Canvas2D;
import org.oxygen.gui.hud.HudSpace;
import org.oxygen.utils.render.ColorUtils;
import org.oxygen.utils.render.RenderUtil;
import org.lwjgl.input.Mouse;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiChat;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.util.IChatComponent;

@Mixin(GuiChat.class)
public class MixinGuiChat extends GuiScreen {
	
	@Shadow
    protected GuiTextField inputField;

    @Unique
    private final Canvas2D oxygen$chatBarCanvas = new Canvas2D();
    @Unique
    private String oxygen$visibleText = "";
    @Unique
    private float oxygen$inputDrawX = 0f;
    @Unique
    private float oxygen$inputTextTop = 0f;

    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        Minecraft minecraft = Minecraft.getMinecraft();
        ScaledResolution sr = new ScaledResolution(minecraft);
        VirtualCanvas.Transform t = VirtualCanvas.INSTANCE.transform(sr);
        float s = t.getScale();
        HudSpace space = new HudSpace(sr);
        if (s > 0f) {
            String text = inputField.getText();
            float textW = space.textWidth(text, 18.0F);
            float vx = (1f - t.getOriginX()) / s;
            float vy = ((this.height - 14f) - t.getOriginY()) / s;
            oxygen$chatBarCanvas.begin(sr);
            try {
                oxygen$chatBarCanvas.rect(
                    vx, vy, (textW + 11f) / s, 13f / s,
                    RenderUtil.reAlpha(ColorUtils.BLACK.getColor(), 0.5F)
                );
                oxygen$chatBarCanvas.rect(vx, vy, 1.5f / s, 13f / s, ColorUtils.WHITE.getColor());
                oxygen$drawInputField(space, text);
                oxygen$chatBarCanvas.flush();
            } finally {
                oxygen$chatBarCanvas.end();
            }
            oxygen$drawInputText();
        }
        IChatComponent ichatcomponent = this.mc.ingameGUI.getChatGUI().getChatComponent(Mouse.getX(), Mouse.getY());

        if (ichatcomponent != null && ichatcomponent.getChatStyle().getChatHoverEvent() != null)
        {
            this.handleComponentHover(ichatcomponent, mouseX, mouseY);
        }

        super.drawScreen(mouseX, mouseY, partialTicks);
    }


    @Unique
    private void oxygen$drawInputField(HudSpace space, String text) {
        final float fontPx = 18.0F;
        float textH = space.textHeight(fontPx);
        int fieldX = inputField.xPosition;
        int fieldY = inputField.yPosition;
        int fieldW = inputField.width;
        int fieldH = inputField.height;
        float textTop = fieldY + (fieldH - textH) / 2.0F;
        float startX = fieldX + 2.0F;
        int len = text.length();
        int caret = Math.max(0, Math.min(inputField.getCursorPosition(), len));
        int end = Math.max(0, Math.min(inputField.getSelectionEnd(), len));

        float available = Math.max(1.0F, fieldW - 4.0F);
        float caretLocal = space.textWidth(text.substring(0, caret), fontPx);
        float scroll = Math.max(0.0F, caretLocal - available);

        // Clip to the visible prefix in text space; Canvas2D scissor is skipped because SLUG text
        // draws through the fixed-function pipeline and can be clipped out by an FBO-sized scissor box.
        int first = 0;
        while (first < caret && space.textWidth(text.substring(first, caret), fontPx) > available) first++;
        int last = len;
        while (last > first && space.textWidth(text.substring(first, last), fontPx) > available) last--;

        float drawX = startX - scroll + space.textWidth(text.substring(0, first), fontPx);
        oxygen$visibleText = text.substring(first, last);
        oxygen$inputDrawX = drawX;
        oxygen$inputTextTop = textTop;

        if (caret != end) {
            int selStart = Math.max(first, Math.min(caret, end));
            int selEnd = Math.min(last, Math.max(caret, end));
            if (selEnd > selStart) {
                float x0 = space.textWidth(text.substring(first, selStart), fontPx);
                float x1 = space.textWidth(text.substring(first, selEnd), fontPx);
                oxygen$chatBarCanvas.rect(
                    space.vx(drawX + x0), space.vy(fieldY + 1.0F),
                    space.vs(Math.max(1.0F, x1 - x0)), space.vs(fieldH - 2.0F),
                    0x803030FF
                );
            }
        }
        if (inputField.isFocused() && (System.currentTimeMillis() / 500L) % 2L == 0L) {
            float caretX = space.textWidth(text.substring(first, Math.min(caret, last)), fontPx);
            oxygen$chatBarCanvas.rect(
                space.vx(drawX + caretX), space.vy(textTop),
                space.vs(1.0F), space.vs(textH),
                0xFFD0D0D0
            );
        }
    }

    /** Input text goes through SLUG's own renderer, matching the chat line path. */
    @Unique
    private void oxygen$drawInputText() {
        if (oxygen$visibleText.isEmpty()) return;
        GlStateManager.pushMatrix();
        try {
            GlStateManager.enableBlend();
            Oxygen.INSTANCE.fontmanager.font(18).drawStringWithShadow(
                oxygen$visibleText, oxygen$inputDrawX, oxygen$inputTextTop, 0xFFE0E0E0
            );
        } finally {
            GlStateManager.popMatrix();
            GlStateManager.color(1.0F, 1.0F, 1.0F, 1.0F);
        }
    }
}

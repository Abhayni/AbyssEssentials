package com.abysslauncher.essentials.ui;

import com.abysslauncher.essentials.api.PortalApi;
import com.abysslauncher.essentials.auth.PortalAuthClient;
import com.abysslauncher.essentials.auth.PortalSession;
import java.util.Optional;
import java.util.function.Consumer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Style;
import net.minecraft.text.Text;

/**
 * In-game Abyss account login screen (Obsidian/Magma/Cyan theme).
 * Lets players sign in directly inside Minecraft when the launcher did not supply session.json
 * (or when their session expired with HTTP 401), using either:
 *   1. Abyss ID / Username / Email + Password (password is masked and NEVER saved to disk)
 *   2. Direct Bearer Session Token (verified against /api/launcher/bootstrap before saving)
 */
public final class AbyssLoginScreen extends Screen {
    private final Screen parent;
    private final Consumer<PortalSession> onSuccess;
    private final String reason;

    private boolean tokenMode = false;
    private boolean busy = false;
    private String statusText = "";
    private String errorText = "";

    private TextFieldWidget portalUrlField;
    private TextFieldWidget identifierField;
    private TextFieldWidget passwordField;
    private TextFieldWidget tokenField;
    private ButtonWidget passwordTabBtn;
    private ButtonWidget tokenTabBtn;
    private ButtonWidget signInBtn;
    private ButtonWidget signOutBtn;

    private String draftPortalUrl = PortalSession.DEFAULT_PORTAL_URL;
    private String draftIdentifier = "";
    private String draftPassword = "";
    private String draftToken = "";

    public AbyssLoginScreen(Screen parent, String reason, Consumer<PortalSession> onSuccess) {
        super(Text.literal("Abyss Login"));
        this.parent = parent;
        this.reason = reason == null ? "" : reason;
        this.onSuccess = onSuccess;
        PortalSession.read().ifPresent(s -> {
            String saved = s.portalUri().toString();
            this.draftPortalUrl = saved.startsWith(PortalSession.LEGACY_CLOUD_RUN_URL)
                    ? PortalSession.DEFAULT_PORTAL_URL : saved;
        });
    }

    @Override
    protected void init() {
        clearChildren();
        int panelW = Math.min(360, width - 28);
        int left = (width - panelW) / 2;
        int fieldW = panelW - 28;
        int x = left + 14;
        int y = Math.max(44, (height - 232) / 2 + 24);

        passwordTabBtn = addDrawableChild(ButtonWidget.builder(
                Text.literal(tokenMode ? "ID / Password" : "[ID / Password]"),
                b -> { captureDrafts(); tokenMode = false; errorText = ""; init(); }
        ).dimensions(x, y, (fieldW - 6) / 2, 20).build());

        tokenTabBtn = addDrawableChild(ButtonWidget.builder(
                Text.literal(tokenMode ? "[Session Token]" : "Session Token"),
                b -> { captureDrafts(); tokenMode = true; errorText = ""; init(); }
        ).dimensions(x + (fieldW - 6) / 2 + 6, y, (fieldW - 6) / 2, 20).build());

        y += 34;
        portalUrlField = new TextFieldWidget(textRenderer, x, y, fieldW, 20, Text.literal("Portal URL"));
        portalUrlField.setMaxLength(200);
        portalUrlField.setText(draftPortalUrl);
        addDrawableChild(portalUrlField);

        y += 36;
        if (!tokenMode) {
            identifierField = new TextFieldWidget(textRenderer, x, y, fieldW, 20, Text.literal("Abyss ID / Username"));
            identifierField.setMaxLength(128);
            identifierField.setText(draftIdentifier);
            identifierField.setPlaceholder(Text.literal("ABY-XXXX-XXXX or username"));
            addDrawableChild(identifierField);

            y += 36;
            passwordField = new TextFieldWidget(textRenderer, x, y, fieldW, 20, Text.literal("Password"));
            passwordField.setMaxLength(256);
            passwordField.setText(draftPassword);
            passwordField.setPlaceholder(Text.literal("Launcher password (never saved)"));
            passwordField.setRenderTextProvider((text, firstIdx) ->
                    OrderedText.styledForwardsVisitedString("•".repeat(text.length()), Style.EMPTY));
            addDrawableChild(passwordField);
            tokenField = null;
        } else {
            tokenField = new TextFieldWidget(textRenderer, x, y, fieldW, 20, Text.literal("Session Token"));
            tokenField.setMaxLength(PortalSession.MAX_TOKEN_LEN);
            tokenField.setText(draftToken);
            tokenField.setPlaceholder(Text.literal("Paste Bearer token from website/Supabase"));
            tokenField.setRenderTextProvider((text, firstIdx) -> {
                if (text.length() <= 10) {
                    return OrderedText.styledForwardsVisitedString("•".repeat(text.length()), Style.EMPTY);
                }
                String masked = text.substring(0, 4) + "•".repeat(Math.min(24, text.length() - 4));
                return OrderedText.styledForwardsVisitedString(masked, Style.EMPTY);
            });
            addDrawableChild(tokenField);
            identifierField = null;
            passwordField = null;
            y += 36;
        }

        y += 32;
        int btnW = (fieldW - 8) / 2;
        signInBtn = addDrawableChild(ButtonWidget.builder(
                Text.literal(busy ? "Signing in..." : "Sign In"),
                b -> submit()
        ).dimensions(x, y, btnW, 20).build());
        signInBtn.active = !busy;

        addDrawableChild(ButtonWidget.builder(Text.literal("Back"), b -> close())
                .dimensions(x + btnW + 8, y, fieldW - btnW - 8, 20).build());

        Optional<PortalSession> existing = PortalSession.read();
        if (existing.isPresent()) {
            signOutBtn = addDrawableChild(ButtonWidget.builder(Text.literal("Sign Out"), b -> {
                PortalSession.clear();
                PortalApi.clearAuthExpired();
                draftPassword = "";
                draftToken = "";
                statusText = "Signed out.";
                errorText = "";
                init();
            }).dimensions(x, y + 24, fieldW, 18).build());
        } else {
            signOutBtn = null;
        }
    }

    private void captureDrafts() {
        if (portalUrlField != null) draftPortalUrl = portalUrlField.getText();
        if (identifierField != null) draftIdentifier = identifierField.getText();
        if (passwordField != null) draftPassword = passwordField.getText();
        if (tokenField != null) draftToken = tokenField.getText();
    }

    private void submit() {
        if (busy) return;
        captureDrafts();
        errorText = "";
        statusText = tokenMode ? "Verifying token..." : "Signing in...";
        busy = true;
        if (signInBtn != null) signInBtn.active = false;

        var future = tokenMode
                ? PortalAuthClient.verifyToken(draftPortalUrl, draftToken)
                : PortalAuthClient.loginWithPassword(draftPortalUrl, draftIdentifier, draftPassword, "Abyss Essentials MC 1.21.4");

        future.whenComplete((result, err) -> {
            if (client == null) return;
            client.execute(() -> {
                busy = false;
                if (signInBtn != null) signInBtn.active = true;
                if (err != null || result == null || !result.ok()) {
                    statusText = "";
                    errorText = result != null ? result.error() : "Login failed.";
                    return;
                }
                // Clear password draft immediately in memory — NEVER write passwords to disk!
                draftPassword = "";
                if (passwordField != null) passwordField.setText("");

                PortalSession s = result.session();
                boolean saved = PortalSession.save(s.portalUri(), s.token());
                if (!saved) {
                    statusText = "";
                    errorText = "Could not save session.json in abyss_essentials/.";
                    return;
                }
                PortalApi.clearAuthExpired();
                statusText = "Signed in as " + result.username();
                errorText = "";
                if (onSuccess != null) {
                    onSuccess.accept(s);
                } else {
                    close();
                }
            });
        });
    }

    @Override
    public void renderBackground(DrawContext context, int mouseX, int mouseY, float delta) {
        // Rendered once via super.renderBackground() at the start of render() so super.render() never blurs custom Abyss UI.
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.renderBackground(context, mouseX, mouseY, delta);
        context.fill(0, 0, width, height, 0xE80B090A);
        int panelW = Math.min(360, width - 28);
        int panelH = PortalSession.read().isPresent() ? 256 : 234;
        int left = (width - panelW) / 2;
        int top = Math.max(16, (height - panelH) / 2);
        int x = left + 14;

        context.fill(left, top, left + panelW, top + panelH, 0xF5151112);
        context.fill(left, top, left + panelW, top + 3, 0xFF3BA4FF);
        context.drawCenteredTextWithShadow(textRenderer, "Abyss In-Game Login", width / 2, top + 10, 0xFF3BA4FF);

        if (!reason.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, trim(reason, 56), width / 2, top + 21, 0xFFFDE68A);
        }

        int labelBaseY = Math.max(44, (height - 232) / 2 + 24) + 24;
        context.drawTextWithShadow(textRenderer, "Portal URL (HTTPS)", x, labelBaseY, 0xFFA0A0A0);
        if (!tokenMode) {
            context.drawTextWithShadow(textRenderer, "Abyss ID / Username / Email", x, labelBaseY + 36, 0xFFA0A0A0);
            context.drawTextWithShadow(textRenderer, "Password (masked, never saved)", x, labelBaseY + 72, 0xFFA0A0A0);
        } else {
            context.drawTextWithShadow(textRenderer, "Session Bearer Token", x, labelBaseY + 36, 0xFFA0A0A0);
            context.drawTextWithShadow(textRenderer, "Verified via /api/launcher/bootstrap", x, labelBaseY + 72, 0xFF7D6E68);
        }

        super.render(context, mouseX, mouseY, delta);

        int msgY = top + panelH - 15;
        if (!errorText.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, PlainText.fromUntrusted(trim(errorText, 58)), width / 2, msgY, 0xFFFF8D7D);
        } else if (!statusText.isBlank()) {
            context.drawCenteredTextWithShadow(textRenderer, PlainText.fromUntrusted(trim(statusText, 58)), width / 2, msgY, 0xFF3FD466);
        }
    }

    @Override
    public void close() {
        draftPassword = "";
        if (passwordField != null) passwordField.setText("");
        if (client != null) client.setScreen(parent);
    }

    @Override
    public boolean shouldPause() { return false; }

    private static String trim(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text : text.substring(0, max - 3) + "...";
    }
}

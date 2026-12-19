package com.forgemagic.fabric.client;

import com.forgemagic.api.ClassId;
import com.forgemagic.api.SkillDefinition;
import com.forgemagic.skills.ContentCatalog;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.Arrays;

/** A real interactive screen; gameplay remains validated by the server command handlers. */
public final class ForgeSoloPanelScreen extends Screen {
    private final String data;
    private final String className;
    private final String[] skillIds;
    private final int upgradePoints;
    private final double cooldownReduction;
    private final double manaReduction;
    private final double strengthEnhancement;
    private final int page;
    private final boolean menuMode;
    private final String menuTitle;

    public ForgeSoloPanelScreen(String data) { this(data, 0); }

    private ForgeSoloPanelScreen(String data, int page) {
        super(titleFor(data));
        this.data = data == null ? "" : data;
        this.page = Math.max(0, page);
        String[] parts = this.data.split("\\|", 6);
        menuMode = parts.length >= 3 && "MENU".equals(parts[0]);
        menuTitle = menuMode ? parts[1] : "FERN / SKILL DECK";
        className = parts.length == 0 || parts[0].isBlank() ? "NOVICE" : parts[0];
        upgradePoints = number(parts, 1, 0);
        cooldownReduction = decimal(parts, 2);
        manaReduction = decimal(parts, 3);
        strengthEnhancement = decimal(parts, 4);
        skillIds = parts.length < 6 || parts[5].isBlank() ? new String[0] : parts[5].split(",", -1);
    }

    private static Component titleFor(String data) {
        String[] parts = data == null ? new String[0] : data.split("\\|", 6);
        if (parts.length >= 3 && "MENU".equals(parts[0])) return Component.literal(parts[1]);
        String clazz = parts.length == 0 || parts[0].isBlank() ? "NOVICE" : parts[0];
        return Component.literal("FERN  /  " + clazz + " SKILL DECK");
    }

    @Override
    protected void init() {
        if (menuMode) {
            String[] parts = data.split("\\|", 3);
            String[] entries = parts.length < 3 || parts[2].isBlank() ? new String[0] : parts[2].split(";");
            int columns = this.width >= 520 ? 2 : 1;
            int gap = 8;
            int buttonWidth = Math.max(100, Math.min(260, (this.width - 32 - gap * (columns - 1)) / columns));
            int buttonHeight = 34;
            int totalWidth = columns * buttonWidth + (columns - 1) * gap;
            int startX = (this.width - totalWidth) / 2;
            int startY = Math.max(48, this.height / 4);
            for (int i = 0; i < entries.length; i++) {
                String[] entry = entries[i].split(">", 2);
                if (entry.length != 2) continue;
                int x = startX + (i % columns) * (buttonWidth + gap);
                int y = startY + (i / columns) * (buttonHeight + gap);
                String label = entry[0];
                String command = entry[1];
                addRenderableWidget(Button.builder(Component.literal(label), button -> runCommand(command))
                        .bounds(x, y, buttonWidth, buttonHeight).build());
            }
            int closeWidth = Math.min(180, Math.max(90, this.width - 24));
            addRenderableWidget(Button.builder(Component.literal("CLOSE"), button -> onClose())
                    .bounds((this.width - closeWidth) / 2, this.height - 42, closeWidth, 30).build());
            return;
        }
        int margin = Math.min(16, Math.max(8, this.width / 20));
        int usableWidth = Math.max(1, this.width - margin * 2);
        int columns = usableWidth >= 560 ? 3 : usableWidth >= 280 ? 2 : 1;
        int gapX = 8;
        int buttonWidth = Math.max(1, (usableWidth - gapX * (columns - 1)) / columns);
        int buttonHeight = this.height < 220 ? 24 : 32;
        int gapY = 6;
        int startY = Math.max(36, Math.min(60, this.height / 4));
        int footerReserve = this.height < 220 ? 100 : 116;
        int availableGridHeight = Math.max(buttonHeight, this.height - startY - footerReserve);
        int rows = Math.max(1, Math.min(5, (availableGridHeight + gapY) / (buttonHeight + gapY)));
        int pageSize = columns * rows;
        int pageCount = Math.max(1, (skillIds.length + pageSize - 1) / pageSize);
        int currentPage = Math.min(page, pageCount - 1);
        int startIndex = currentPage * pageSize;
        int endIndex = Math.min(skillIds.length, startIndex + pageSize);
        int contentWidth = columns * buttonWidth + (columns - 1) * gapX;
        int startX = (this.width - contentWidth) / 2;

        for (int index = startIndex; index < endIndex; index++) {
            String id = skillIds[index];
            int localIndex = index - startIndex;
            int row = localIndex / columns;
            int column = localIndex % columns;
            int x = startX + column * (buttonWidth + gapX);
            int y = startY + row * (buttonHeight + gapY);
            String fullLabel = String.format("%02d  %s", index + 1, displayName(id));
            String label = fitText(fullLabel, Math.max(1, buttonWidth - 16));
            addRenderableWidget(Button.builder(Component.literal(label), button -> cast(id))
                    .bounds(x, y, buttonWidth, buttonHeight).build());
        }

        int footerHeight = Math.min(buttonHeight, Math.max(20, this.height - 8));
        int closeY = Math.max(0, this.height - footerHeight - 5);
        if (pageCount > 1) {
            int navY = Math.max(startY + buttonHeight + 4, closeY - footerHeight * 2 - 10);
            int navWidth = Math.min(124, Math.max(58, (this.width - 32) / 2));
            int navGap = 8;
            int navStartX = (this.width - (navWidth * 2 + navGap)) / 2;
            if (currentPage > 0) addRenderableWidget(Button.builder(Component.literal("‹ PREVIOUS"), button ->
                    Minecraft.getInstance().setScreenAndShow(new ForgeSoloPanelScreen(data, currentPage - 1)))
                    .bounds(navStartX, navY, navWidth, footerHeight).build());
            if (currentPage + 1 < pageCount) addRenderableWidget(Button.builder(Component.literal("NEXT ›"), button ->
                    Minecraft.getInstance().setScreenAndShow(new ForgeSoloPanelScreen(data, currentPage + 1)))
                    .bounds(navStartX + navWidth + navGap, navY, navWidth, footerHeight).build());
        }

        int upgradeY = Math.max(startY + buttonHeight + 4, closeY - footerHeight - 5);
        int upgradeGap = 5;
        int upgradeWidth = Math.max(1, (this.width - 32 - upgradeGap * 2) / 3);
        int upgradeStart = (this.width - (upgradeWidth * 3 + upgradeGap * 2)) / 2;
        addRenderableWidget(Button.builder(Component.literal("CDR +0.005"), button -> upgrade("cooldown"))
                .bounds(upgradeStart, upgradeY, upgradeWidth, footerHeight).build());
        addRenderableWidget(Button.builder(Component.literal("MU +0.007"), button -> upgrade("mana"))
                .bounds(upgradeStart + upgradeWidth + upgradeGap, upgradeY, upgradeWidth, footerHeight).build());
        addRenderableWidget(Button.builder(Component.literal("STR +0.03"), button -> upgrade("strength"))
                .bounds(upgradeStart + (upgradeWidth + upgradeGap) * 2, upgradeY, upgradeWidth, footerHeight).build());
        int closeWidth = Math.min(170, Math.max(80, this.width - 24));
        addRenderableWidget(Button.builder(Component.literal("Close"), button -> onClose())
                .bounds((this.width - closeWidth) / 2, closeY, closeWidth, footerHeight).build());
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        super.extractRenderState(graphics, mouseX, mouseY, delta);
        if (menuMode) {
            graphics.centeredText(font, menuTitle, width / 2, 18, 0xFFE2B85B);
            return;
        }
        String status = "Upgrade points: " + upgradePoints + "   CDR " + format(cooldownReduction)
                + "   MU " + format(manaReduction) + "   STR " + format(strengthEnhancement);
        graphics.centeredText(font, status, width / 2, 18, 0xFFE2B85B);
    }

    private String fitText(String value, int maxWidth) {
        String text = value == null ? "" : value;
        if (font.width(text) <= maxWidth) return text;
        String ellipsis = "…";
        while (!text.isEmpty() && font.width(text + ellipsis) > maxWidth) text = text.substring(0, text.length() - 1);
        return text.isEmpty() ? "" : text + ellipsis;
    }

    private void runCommand(String command) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && !command.isBlank()) client.player.connection.sendCommand(command);
    }

    private void cast(String skillId) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null && !skillId.isBlank()) client.player.connection.sendCommand("skills cast " + skillId);
    }

    private void upgrade(String track) {
        Minecraft client = Minecraft.getInstance();
        if (client.player != null) client.player.connection.sendCommand("skills upgrade " + track);
    }

    private String displayName(String skillId) {
        try {
            ClassId classId = ClassId.valueOf(className.toUpperCase(java.util.Locale.ROOT));
            return ContentCatalog.routeSkills(classId).stream().filter(skill -> skill.id().equals(skillId))
                    .map(SkillDefinition::displayName).findFirst().orElseGet(() -> shortName(skillId));
        } catch (IllegalArgumentException ignored) { return shortName(skillId); }
    }

    private static String shortName(String id) {
        String value = id == null ? "" : id;
        String[] parts = value.split("\\.");
        if (parts.length > 1) value = String.join(" ", Arrays.copyOfRange(parts, 1, parts.length));
        value = value.replace('_', ' ');
        return value.length() > 28 ? value.substring(0, 27) + "…" : value;
    }

    private static int number(String[] parts, int index, int fallback) {
        try { return index < parts.length ? Integer.parseInt(parts[index]) : fallback; }
        catch (RuntimeException ignored) { return fallback; }
    }

    private static double decimal(String[] parts, int index) {
        try { return index < parts.length ? Double.parseDouble(parts[index]) : 0.0; }
        catch (RuntimeException ignored) { return 0.0; }
    }

    private static String format(double value) { return String.format(java.util.Locale.ROOT, "%.3f", value); }
    @Override public boolean isPauseScreen() { return false; }
}

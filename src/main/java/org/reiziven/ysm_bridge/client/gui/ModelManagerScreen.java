package org.reiziven.ysm_bridge.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import org.joml.Quaternionf;
import org.reiziven.ysm_bridge.YsmBridgeServerConfig;
import org.reiziven.ysm_bridge.client.ClientAssignments;
import org.reiziven.ysm_bridge.client.YsmBridgeConfig;
import org.reiziven.ysm_bridge.spawn.Overrides;
import org.reiziven.ysm_bridge.spawn.Overrides.Option;
import org.reiziven.ysm_bridge.client.ysm.YsmEntityRenderer;
import org.reiziven.ysm_bridge.network.MenuNetwork;
import org.reiziven.ysm_bridge.spawn.SpawnSettings;
import org.reiziven.ysm_bridge.ysm_bridge;

import java.util.*;

/**
 * Model manager: one screen, three panels.
 * Left: entities (click, Ctrl+click, Shift+click). Middle: models; clicking one adds it to or removes it
 * from the selected entities. Right: what the selection currently has. Nothing is sent until Save.
 */
public class ModelManagerScreen extends Screen {
    private static final int M = 6, PANEL_TOP = 20, ROW = 22, CHIP = 14, CARD_W = 64, CARD_H = 82, GAP = 4;
    private static final float VIEW_YAW = -25.0F;
    private static final int PANEL = 0xB0101014, LINE = 0xFF3A3A44, ACCENT = 0xFF5BD16A, PARTIAL = 0xFFE0B040, DANGER = 0xFFE06060;
    private static final int LIST = 0, GRID = 1, CHIPS = 2, SETTINGS = 3, AREAS = 4, LINE_H = 16;
    /** Rows of the settings tab: group headers and options. */
    private static final Object[] LINES = {
            "group_hitbox", Option.HITBOX_ENABLED, Option.HITBOX_MODE, Option.HITBOX_SCALE,
            "group_scale", Option.SCALE_ENABLED, Option.SCALE_MODE, Option.SCALE_MIN, Option.SCALE_MAX,
            "group_nametag", Option.NAME_TAG_ENABLED, Option.NAME_TAG_DISTANCE,
            "group_swing", Option.SWING_ENABLED, Option.SWING_INTERVAL, Option.SWING_RANGE};

    private static boolean settingsTab;
    private static final Map<String, String> settingsClipboard = new TreeMap<>();
    private final Map<String, Map<String, String>> overrides = new TreeMap<>();
    private Button previewButton;

    private static boolean previewOn = true;
    private static String lastSelected;
    private static final Set<String> clipboard = new LinkedHashSet<>();
    private static int nextDummyId = -10000;

    private record Row(String id, String name, String mod, String search, EntityType<?> type) {
    }

    private enum Filter { ALL, CONFIGURED, UNCONFIGURED }

    private final List<Row> allRows = new ArrayList<>();
    private final Map<String, Row> rowsById = new HashMap<>();
    private final List<Row> rows = new ArrayList<>();
    private final List<String> allModels = new ArrayList<>();
    private final List<String> models = new ArrayList<>();
    private final Set<String> available;
    private final Map<String, Set<String>> assigned = new TreeMap<>();
    private final Set<String> disabled = new TreeSet<>();
    private final Set<String> selected = new LinkedHashSet<>();
    private final Map<String, LivingEntity> entityDummies = new HashMap<>();
    private final Map<String, LivingEntity> modelDummies = new HashMap<>();

    private final int[] scroll = new int[AREAS];
    private int dragging = -1;
    private String entityQuery = "", modelQuery = "", savedState;
    private Filter filter = Filter.ALL;
    private String anchor, focusedModel, hoveredModel;

    private int leftW, midX, midW, rightX, rightW, panelBottom, previewH;
    private EditBox entitySearch, modelSearch;
    private Button saveButton, spawnButton, copyButton, pasteButton, clearButton;

    public static void open(List<String> availableModels, SpawnSettings.Data settings) {
        Minecraft.getInstance().setScreen(new ModelManagerScreen(availableModels, settings));
    }

    @SuppressWarnings("unchecked")
    private ModelManagerScreen(List<String> availableModels, SpawnSettings.Data settings) {
        super(tr("title"));
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            if (type == EntityType.PLAYER) {
                continue;
            }
            try {
                if (!DefaultAttributes.hasSupplier((EntityType<? extends LivingEntity>) type)) {
                    continue;
                }
            } catch (RuntimeException | LinkageError exception) {
                continue;
            }
            var key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            String name = type.getDescription().getString();
            Row row = new Row(key.toString(), name, key.getNamespace(), (name + " " + key).toLowerCase(Locale.ROOT), type);
            allRows.add(row);
            rowsById.put(row.id, row);
        }
        allRows.sort(Comparator.comparing(row -> row.name.toLowerCase(Locale.ROOT)));

        available = new HashSet<>(availableModels);
        if (settings.entityModels != null) {
            settings.entityModels.forEach((id, model) -> assigned.put(id, new LinkedHashSet<>(List.of(model))));
        }
        if (settings.entityPools != null) {
            settings.entityPools.forEach((id, pool) -> {
                if (pool != null && !pool.isEmpty()) {
                    assigned.put(id, new LinkedHashSet<>(pool));
                }
            });
        }
        overrides.putAll(Overrides.clean(settings.overrides));
        for (String id : assigned.keySet()) {
            if (!settings.enabledEntities.contains(id)) {
                disabled.add(id);
            }
        }
        Set<String> all = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        all.addAll(availableModels);
        assigned.values().forEach(all::addAll);
        allModels.addAll(all);

        if (lastSelected != null && rowsById.containsKey(lastSelected)) {
            selected.add(lastSelected);
        } else if (!allRows.isEmpty()) {
            selected.add(allRows.get(0).id);
        }
        anchor = selected.isEmpty() ? null : selected.iterator().next();
        savedState = state();
    }

    private static Component tr(String key, Object... args) {
        return Component.translatable("screen.ysm_bridge." + key, args);
    }

    // ------------------------------------------------------------------ widgets

    @Override
    protected void init() {
        leftW = clamp(width * 24 / 100, 108, 170);
        rightW = clamp(width * 26 / 100, 118, 180);
        midX = M + leftW + 4;
        rightX = width - M - rightW;
        midW = rightX - 4 - midX;
        panelBottom = height - 28;
        previewH = clamp((panelBottom - PANEL_TOP) * 36 / 100, 44, 140);

        entitySearch = search(M + 3, leftW - 6, "search_entities", entityQuery, text -> {
            entityQuery = text;
            scroll[LIST] = 0;
            refilter();
        });
        addRenderableWidget(Button.builder(filterText(), b -> {
            filter = Filter.values()[(filter.ordinal() + 1) % Filter.values().length];
            b.setMessage(filterText());
            scroll[LIST] = 0;
            refilter();
        }).bounds(M + 3, PANEL_TOP + 22, leftW - 6, 16).build());

        modelSearch = search(midX + 63, midW - 110, "search_models", modelQuery, text -> {
            modelQuery = text;
            scroll[GRID] = 0;
            refilter();
        });
        previewButton = addRenderableWidget(Button.builder(tr(previewOn ? "preview_on" : "preview_off"), b -> {
            previewOn = !previewOn;
            b.setMessage(tr(previewOn ? "preview_on" : "preview_off"));
        }).bounds(midX + midW - 45, PANEL_TOP + 3, 42, 16).build());
        addRenderableWidget(Button.builder(tr(settingsTab ? "tab_models" : "tab_settings"), b -> {
            settingsTab = !settingsTab;
            b.setMessage(tr(settingsTab ? "tab_models" : "tab_settings"));
        }).bounds(midX + 3, PANEL_TOP + 3, 58, 16).build());

        int bx = rightX + 3, bw = rightW - 6, third = (bw - 4) / 3;
        spawnButton = addRenderableWidget(Button.builder(tr("spawn_on"), b -> toggleSpawn())
                .bounds(bx, panelBottom - 38, bw, 16).build());
        copyButton = addRenderableWidget(Button.builder(tr("copy"), b -> {
            String first = selected.iterator().next();
            if (settingsTab) {
                settingsClipboard.clear();
                settingsClipboard.putAll(overrides.getOrDefault(first, Map.of()));
            } else {
                clipboard.clear();
                clipboard.addAll(assigned.getOrDefault(first, Set.of()));
            }
        }).bounds(bx, panelBottom - 19, third, 16).build());
        pasteButton = addRenderableWidget(Button.builder(tr("paste"), b -> {
            for (String id : selected) {
                if (settingsTab) {
                    overrides.put(id, new TreeMap<>(settingsClipboard));
                } else {
                    assigned.put(id, new LinkedHashSet<>(clipboard));
                    disabled.remove(id);
                }
            }
        }).bounds(bx + third + 2, panelBottom - 19, third, 16).build());
        clearButton = addRenderableWidget(Button.builder(tr("clear"), b -> {
            for (String id : selected) {
                if (settingsTab) {
                    overrides.remove(id);
                } else {
                    assigned.remove(id);
                    disabled.remove(id);
                }
            }
        }).bounds(bx + 2 * (third + 2), panelBottom - 19, bw - 2 * (third + 2), 16).build());

        saveButton = addRenderableWidget(Button.builder(tr("save"), b -> save())
                .bounds(width - M - 164, height - 24, 80, 20).build());
        addRenderableWidget(Button.builder(tr("close"), b -> onClose())
                .bounds(width - M - 80, height - 24, 80, 20).build());
        refilter();
    }

    private EditBox search(int x, int w, String key, String value, java.util.function.Consumer<String> onChange) {
        EditBox box = new EditBox(font, x, PANEL_TOP + 3, w, 16, tr(key));
        box.setMaxLength(100);
        box.setHint(tr(key));
        box.setValue(value);
        box.setResponder(onChange);
        return addRenderableWidget(box);
    }

    private Component filterText() {
        return tr("filter_" + filter.name().toLowerCase(Locale.ROOT));
    }

    // ------------------------------------------------------------------ state

    private void refilter() {
        // "@mod" terms match the namespace, everything else the name or id
        String[] terms = entityQuery.trim().toLowerCase(Locale.ROOT).split("\\s+");
        rows.clear();
        for (Row row : allRows) {
            boolean has = assigned.containsKey(row.id);
            if (filter == Filter.CONFIGURED && !has || filter == Filter.UNCONFIGURED && has) {
                continue;
            }
            if (Arrays.stream(terms).allMatch(t -> t.startsWith("@") ? row.mod.contains(t.substring(1)) : row.search.contains(t))) {
                rows.add(row);
            }
        }
        String query = modelQuery.trim().toLowerCase(Locale.ROOT);
        models.clear();
        for (String model : allModels) {
            if (model.toLowerCase(Locale.ROOT).contains(query)) {
                models.add(model);
            }
        }
    }

    private int have(String model) {
        int count = 0;
        for (String id : selected) {
            if (assigned.getOrDefault(id, Set.of()).contains(model)) {
                count++;
            }
        }
        return count;
    }

    /** If every selected entity has the model it is removed, otherwise it is added to all of them. */
    private void toggleModel(String model) {
        if (selected.isEmpty()) {
            return;
        }
        boolean remove = have(model) == selected.size();
        for (String id : selected) {
            if (remove) {
                removeModel(id, model);
            } else {
                assigned.computeIfAbsent(id, k -> new LinkedHashSet<>()).add(model);
            }
        }
        focusedModel = remove ? null : model;
    }

    private void removeModel(String id, String model) {
        Set<String> set = assigned.get(id);
        if (set != null && set.remove(model) && set.isEmpty()) {
            assigned.remove(id);
            disabled.remove(id);
        }
    }

    private void toggleSpawn() {
        boolean enable = selected.stream().anyMatch(disabled::contains);
        for (String id : selected) {
            if (enable) {
                disabled.remove(id);
            } else if (assigned.containsKey(id)) {
                disabled.add(id);
            }
        }
    }

    /** Models of the selection, in the order they were added. */
    private List<String> selectionModels() {
        Set<String> out = new LinkedHashSet<>();
        for (String id : selected) {
            out.addAll(assigned.getOrDefault(id, Set.of()));
        }
        return new ArrayList<>(out);
    }

    private String state() {
        return assigned.toString() + disabled + Overrides.clean(overrides);
    }

    private boolean dirty() {
        return !state().equals(savedState);
    }

    private void save() {
        SpawnSettings.Data data = new SpawnSettings.Data();
        data.enabledEntities = new ArrayList<>();
        data.entityModels = new LinkedHashMap<>();
        data.entityPools = new LinkedHashMap<>();
        assigned.forEach((id, set) -> {
            if (set.isEmpty()) {
                return;
            }
            if (set.size() == 1) {
                data.entityModels.put(id, set.iterator().next());
            } else {
                data.entityPools.put(id, new ArrayList<>(set));
            }
            if (!disabled.contains(id)) {
                data.enabledEntities.add(id);
            }
        });
        data.overrides = Overrides.clean(overrides);
        MenuNetwork.sendSave(data);
        savedState = state();
        refilter();
    }

    @Override
    public void onClose() {
        if (!dirty()) {
            super.onClose();
            return;
        }
        minecraft.setScreen(new ConfirmScreen(discard -> minecraft.setScreen(discard ? null : this),
                tr("discard_title"), tr("discard_message")));
    }

    // ------------------------------------------------------------------ geometry

    private int areaX(int area) {
        return area == LIST ? M + 3 : area == CHIPS ? rightX + 3 : midX + 3;
    }

    private int areaW(int area) {
        return (area == LIST ? leftW : area == CHIPS ? rightW : midW) - 6;
    }

    private int areaTop(int area) {
        return area == LIST ? PANEL_TOP + 41 : area == CHIPS ? PANEL_TOP + 29 + previewH + 14 : PANEL_TOP + 23;
    }

    private int areaBottom(int area) {
        return area == LIST ? panelBottom - 3 : area == CHIPS ? panelBottom - 42 : panelBottom - 14;
    }

    private int columns() {
        return Math.max(1, (areaW(GRID) - 4 + GAP) / (CARD_W + GAP));
    }

    private int gridLeft() {
        return areaX(GRID) + Math.max(0, (areaW(GRID) - 4 - (columns() * (CARD_W + GAP) - GAP)) / 2);
    }

    private int contentHeight(int area) {
        if (area == LIST) {
            return rows.size() * ROW;
        }
        if (area == SETTINGS) {
            return LINES.length * LINE_H;
        }
        if (area == CHIPS) {
            return selectionModels().size() * CHIP;
        }
        return (models.size() + columns() - 1) / columns() * (CARD_H + GAP);
    }

    private int maxScroll(int area) {
        return active(area) ? Math.max(0, contentHeight(area) - (areaBottom(area) - areaTop(area))) : 0;
    }

    private boolean active(int area) {
        return area == GRID ? !settingsTab : area != SETTINGS || settingsTab;
    }

    private boolean over(double mx, double my, int area) {
        return active(area) && inside(mx, my, areaX(area), areaTop(area), areaW(area), areaBottom(area) - areaTop(area));
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    private String fit(String text, int w) {
        return font.width(text) <= w ? text : font.plainSubstrByWidth(text, w - font.width("..")) + "..";
    }

    // ------------------------------------------------------------------ rendering

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float partialTick) {
        renderBackground(g);
        panel(g, M, leftW);
        panel(g, midX, midW);
        panel(g, rightX, rightW);
        for (int area = 0; area < AREAS; area++) {
            if (active(area)) {
                scroll[area] = clamp(scroll[area], 0, maxScroll(area));
            }
        }
        updateButtons();
        super.render(g, mouseX, mouseY, partialTick);
        g.drawString(font, title, M, 7, 0xFFFFFF);

        Component tooltip = renderList(g, mouseX, mouseY);
        Component gridTip = settingsTab ? renderSettings(g, mouseX, mouseY) : renderGrid(g, mouseX, mouseY);
        Component detailTip = renderDetail(g, mouseX, mouseY);
        for (int area = 0; area < AREAS; area++) {
            scrollbar(g, area);
        }

        long active = assigned.keySet().stream().filter(id -> !disabled.contains(id)).count();
        Component status = tr("configured_count", active);
        g.drawString(font, status, M, height - 18, 0xAAAAAA);
        g.drawString(font, tr(dirty() ? "unsaved" : "saved"), M + font.width(status) + 10, height - 18, dirty() ? PARTIAL : 0x666666);

        Component tip = tooltip != null ? tooltip : gridTip != null ? gridTip : detailTip;
        if (tip != null) {
            g.renderTooltip(font, font.split(tip, 200), mouseX, mouseY);
        }
    }

    private void updateButtons() {
        boolean configured = selected.stream().anyMatch(assigned::containsKey);
        long off = selected.stream().filter(disabled::contains).count();
        spawnButton.active = configured;
        spawnButton.setMessage(tr(off == 0 ? "spawn_on" : off == selected.size() ? "spawn_off" : "spawn_mixed"));
        boolean custom = selected.stream().anyMatch(overrides::containsKey);
        copyButton.active = selected.size() == 1 && (settingsTab ? custom : configured);
        pasteButton.active = !selected.isEmpty() && !(settingsTab ? settingsClipboard.isEmpty() : clipboard.isEmpty());
        clearButton.active = settingsTab ? custom : configured;
        modelSearch.visible = !settingsTab;
        previewButton.visible = !settingsTab;
        saveButton.active = dirty();
    }

    private void panel(GuiGraphics g, int x, int w) {
        g.fill(x, PANEL_TOP, x + w, panelBottom, PANEL);
        g.renderOutline(x, PANEL_TOP, w, panelBottom - PANEL_TOP, LINE);
    }

    private void scrollbar(GuiGraphics g, int area) {
        int max = maxScroll(area);
        if (max == 0) {
            return;
        }
        int top = areaTop(area), h = areaBottom(area) - top, x = areaX(area) + areaW(area) - 3;
        int thumb = Math.max(12, h * h / contentHeight(area));
        int y = top + (h - thumb) * scroll[area] / max;
        g.fill(x, top, x + 3, top + h, 0x60000000);
        g.fill(x, y, x + 3, y + thumb, 0xFF8A8A96);
    }

    private Component renderList(GuiGraphics g, int mouseX, int mouseY) {
        int x = areaX(LIST), w = areaW(LIST) - 4, top = areaTop(LIST), bottom = areaBottom(LIST);
        Component tip = null;
        g.enableScissor(x, top, x + w, bottom);
        for (int i = 0; i < rows.size(); i++) {
            int y = top + i * ROW - scroll[LIST];
            if (y + ROW <= top || y >= bottom) {
                continue;
            }
            Row row = rows.get(i);
            boolean sel = selected.contains(row.id);
            boolean hover = over(mouseX, mouseY, LIST) && inside(mouseX, mouseY, x, y, w, ROW);
            if (sel || hover) {
                g.fill(x, y, x + w, y + ROW - 1, sel ? 0xFF34455C : 0x40FFFFFF);
            }
            int count = assigned.getOrDefault(row.id, Set.of()).size();
            boolean off = disabled.contains(row.id);
            String badge = count == 0 ? "" : String.valueOf(count);
            if (count > 0) {
                g.fill(x, y, x + 2, y + ROW - 1, off ? DANGER : ACCENT);
                g.drawString(font, badge, x + w - font.width(badge) - 3, y + 7, off ? DANGER : ACCENT);
            }
            if (overrides.containsKey(row.id)) {
                g.drawString(font, "*", x + w - 8, y + 13, PARTIAL);
            }
            g.drawString(font, fit(row.name, w - 18), x + 5, y + 2, count > 0 ? 0xFFFFFF : 0xC0C0C0);
            g.drawString(font, fit(row.mod, w - 18), x + 5, y + 12, 0x707078);
            if (hover) {
                tip = Component.literal(row.name + " (" + row.id + ")\n").append(tr("tip_select"));
            }
        }
        g.disableScissor();
        if (rows.isEmpty()) {
            g.drawCenteredString(font, tr("empty"), x + w / 2, top + 10, 0x888888);
        }
        return tip;
    }

    private Component renderGrid(GuiGraphics g, int mouseX, int mouseY) {
        hoveredModel = null;
        Component tip = null;
        int top = areaTop(GRID), bottom = areaBottom(GRID), cols = columns(), left = gridLeft();
        g.enableScissor(areaX(GRID), top, areaX(GRID) + areaW(GRID), bottom);
        for (int i = 0; i < models.size(); i++) {
            int x = left + i % cols * (CARD_W + GAP);
            int y = top + i / cols * (CARD_H + GAP) - scroll[GRID];
            if (y + CARD_H <= top || y >= bottom) {
                continue;
            }
            String model = models.get(i);
            int have = have(model);
            boolean all = have > 0 && have == selected.size();
            boolean hover = over(mouseX, mouseY, GRID) && inside(mouseX, mouseY, x, y, CARD_W, CARD_H);
            boolean missing = !available.contains(model);
            g.fill(x, y, x + CARD_W, y + CARD_H, all ? 0xC01E3A24 : hover ? 0xC0383842 : 0xC01C1C22);
            preview(g, model, x + CARD_W / 2, y + CARD_H - 15, CARD_W, CARD_H - 19);
            g.renderOutline(x, y, CARD_W, CARD_H, all ? ACCENT : have > 0 ? PARTIAL : hover ? 0xFFFFFFFF : LINE);
            if (have > 0) {
                g.fill(x + 2, y + 2, x + 12, y + 12, all ? ACCENT : PARTIAL);
                g.drawCenteredString(font, all ? "\u2714" : "-", x + 7, y + 3, 0xFFFFFF);
            }
            g.drawCenteredString(font, fit(model, CARD_W - 4), x + CARD_W / 2, y + CARD_H - 11, missing ? DANGER : 0xE0E0E0);
            if (hover) {
                hoveredModel = model;
                tip = Component.literal(model + "\n").append(tr(missing ? "missing" : all ? "tip_model_remove" : "tip_model_add"));
            }
        }
        g.disableScissor();
        if (models.isEmpty()) {
            g.drawCenteredString(font, tr(allModels.isEmpty() ? "no_models" : "empty"), midX + midW / 2, (top + bottom) / 2, 0x888888);
        }
        g.drawString(font, fit(tr("assign_hint").getString(), midW - 8), midX + 4, panelBottom - 11, 0x80808A);
        return tip;
    }

    private Component renderDetail(GuiGraphics g, int mouseX, int mouseY) {
        int x = areaX(CHIPS), w = areaW(CHIPS);
        Row row = selected.size() == 1 ? rowsById.get(selected.iterator().next()) : null;
        String heading = row != null ? row.name : tr(selected.isEmpty() ? "no_selection" : "selected_many", selected.size()).getString();
        g.drawString(font, fit(heading, w), x, PANEL_TOP + 6, 0xFFFFFF);
        g.drawString(font, fit(row != null ? row.id : "", w), x, PANEL_TOP + 17, 0x707078);

        List<String> list = selectionModels();
        String shown = hoveredModel != null ? hoveredModel
                : list.contains(focusedModel) ? focusedModel : list.isEmpty() ? null : list.get(0);
        int py = PANEL_TOP + 29;
        g.fill(x, py, x + w, py + previewH, 0x80000000);
        g.enableScissor(x, py, x + w, py + previewH);
        if (shown != null) {
            preview(g, shown, x + w / 2, py + previewH - 13, w, previewH - 17);
            g.drawCenteredString(font, fit(shown, w - 4), x + w / 2, py + previewH - 10, 0xE0E0E0);
        } else if (row != null && previewOn) {
            draw(g, entityDummies.computeIfAbsent(row.id, id -> createDummy(row.type)), x + w / 2, py + previewH - 13, w, previewH - 17);
            g.drawCenteredString(font, tr("vanilla"), x + w / 2, py + previewH - 10, 0x888888);
        }
        g.disableScissor();

        int top = areaTop(CHIPS), bottom = areaBottom(CHIPS);
        g.drawString(font, tr("models_header", list.size()), x, top - 11, 0xC0C0C0);
        Component tip = null;
        g.enableScissor(x, top, x + w, bottom);
        for (int i = 0; i < list.size(); i++) {
            int y = top + i * CHIP - scroll[CHIPS];
            String model = list.get(i);
            boolean hover = over(mouseX, mouseY, CHIPS) && inside(mouseX, mouseY, x, y, w - 4, CHIP);
            g.fill(x, y, x + w - 4, y + CHIP - 2, hover ? 0x50FFFFFF : model.equals(shown) ? 0x30FFFFFF : 0x18FFFFFF);
            // chance for one entity; with several selected, how many of them have the model
            String info = row != null ? Math.round(100.0F / list.size()) + "%" : have(model) + "/" + selected.size();
            g.drawString(font, fit(model, w - 26 - font.width(info)), x + 3, y + 2, available.contains(model) ? 0xFFFFFF : DANGER);
            g.drawString(font, info, x + w - 17 - font.width(info), y + 2, 0x909098);
            boolean onX = hover && mouseX >= x + w - 15;
            g.drawString(font, "x", x + w - 12, y + 2, onX ? DANGER : 0x909098);
            if (hover) {
                tip = onX ? tr("tip_model_remove") : Component.literal(model);
            }
        }
        g.disableScissor();
        if (list.isEmpty()) {
            g.drawWordWrap(font, tr(selected.isEmpty() ? "tip_select" : "no_assigned"), x, top + 2, w, 0x888888);
        }
        return tip;
    }

    // ------------------------------------------------------------------ settings

    private static String format(double value) {
        return java.math.BigDecimal.valueOf(Math.round(value * 100) / 100.0).stripTrailingZeros().toPlainString();
    }

    private String configValue(Option option) {
        return switch (option) {
            case HITBOX_ENABLED -> String.valueOf(YsmBridgeServerConfig.hitboxEnabled());
            case HITBOX_MODE -> YsmBridgeServerConfig.hitboxMode().name();
            case HITBOX_SCALE -> format(YsmBridgeServerConfig.hitboxScale());
            case SCALE_ENABLED -> String.valueOf(YsmBridgeConfig.modelScaleEnabled());
            case SCALE_MODE -> YsmBridgeConfig.modelScaleMode().name();
            case SCALE_MIN -> format(YsmBridgeConfig.modelScaleMin());
            case SCALE_MAX -> format(YsmBridgeConfig.modelScaleMax());
            case NAME_TAG_ENABLED -> String.valueOf(YsmBridgeConfig.nameTagEnabled());
            case NAME_TAG_DISTANCE -> format(YsmBridgeConfig.nameTagDistance());
            case SWING_ENABLED -> String.valueOf(YsmBridgeConfig.aggressiveSwingEnabled());
            case SWING_INTERVAL -> format(YsmBridgeConfig.aggressiveSwingInterval());
            case SWING_RANGE -> format(YsmBridgeConfig.aggressiveSwingRange());
        };
    }

    private String own(String id, Option option) {
        return overrides.getOrDefault(id, Map.of()).get(option.key);
    }

    private Component display(Option option, String value) {
        if (option.numeric()) {
            return Component.literal(value);
        }
        return tr("value." + value.toLowerCase(Locale.ROOT));
    }

    private Component renderSettings(GuiGraphics g, int mouseX, int mouseY) {
        hoveredModel = null;
        Component tip = null;
        int x = areaX(SETTINGS), w = areaW(SETTINGS) - 4, top = areaTop(SETTINGS), bottom = areaBottom(SETTINGS);
        g.enableScissor(x, top, x + w, bottom);
        for (int i = 0; i < LINES.length; i++) {
            int y = top + i * LINE_H - scroll[SETTINGS];
            if (y + LINE_H <= top || y >= bottom) {
                continue;
            }
            if (!(LINES[i] instanceof Option option)) {
                g.drawString(font, tr((String) LINES[i]), x + 2, y + 5, ACCENT);
                g.fill(x, y + LINE_H - 2, x + w, y + LINE_H - 1, LINE);
                continue;
            }
            boolean hover = over(mouseX, mouseY, SETTINGS) && inside(mouseX, mouseY, x, y, w, LINE_H);
            g.fill(x, y, x + w, y + LINE_H - 1, hover ? 0x40FFFFFF : 0x14FFFFFF);
            String first = selected.isEmpty() ? null : own(selected.iterator().next(), option);
            boolean mixed = selected.stream().anyMatch(id -> !Objects.equals(own(id, option), first));
            boolean set = selected.stream().anyMatch(id -> own(id, option) != null);
            Component value = mixed ? tr("value.mixed") : display(option, first != null ? first : configValue(option));
            int valueX = x + w - 14 - font.width(value);
            g.drawString(font, fit(tr("opt." + option.key).getString(), valueX - x - 8), x + 4, y + 4, set ? 0xFFFFFF : 0xB0B0B8);
            g.drawString(font, value, valueX, y + 4, set ? PARTIAL : 0x808088);
            if (set) {
                g.drawString(font, "x", x + w - 9, y + 4, hover && mouseX >= x + w - 12 ? DANGER : 0x909098);
            }
            if (hover) {
                tip = hover && set && mouseX >= x + w - 12 ? tr("tip_reset")
                        : tr("tip." + option.key).copy().append("\n").append(tr("config_value", display(option, configValue(option))));
            }
        }
        g.disableScissor();
        g.drawString(font, fit(tr("settings_hint").getString(), midW - 8), midX + 4, panelBottom - 11, 0x80808A);
        return tip;
    }

    private void clickSetting(double mouseX, double mouseY, int button) {
        int i = (int) (mouseY - areaTop(SETTINGS) + scroll[SETTINGS]) / LINE_H;
        if (i >= LINES.length || !(LINES[i] instanceof Option option) || selected.isEmpty()) {
            return;
        }
        boolean set = selected.stream().anyMatch(id -> own(id, option) != null);
        if (set && button == 0 && mouseX >= areaX(SETTINGS) + areaW(SETTINGS) - 16) {
            for (String id : selected) {
                Map<String, String> values = overrides.get(id);
                if (values != null && values.remove(option.key) != null && values.isEmpty()) {
                    overrides.remove(id);
                }
            }
            return;
        }
        String current = own(selected.iterator().next(), option);
        if (current == null) {
            current = configValue(option);
        }
        int direction = button == 0 ? 1 : -1;
        String next;
        if (option.numeric()) {
            double number = Double.parseDouble(current) + direction * option.step * (hasShiftDown() ? 10 : 1);
            next = format(Math.max(option.min, Math.min(option.max, number)));
        } else {
            next = option.choices.get(Math.floorMod(option.choices.indexOf(current) + direction, option.choices.size()));
        }
        for (String id : selected) {
            overrides.computeIfAbsent(id, k -> new TreeMap<>()).put(option.key, next);
        }
    }

    // ------------------------------------------------------------------ preview

    private LivingEntity createDummy(EntityType<?> type) {
        if (minecraft.level == null) {
            return null;
        }
        try {
            Entity entity = type.create(minecraft.level);
            if (entity instanceof LivingEntity living) {
                // negative id: a preview must never share an assignment with a real entity
                living.setId(nextDummyId--);
                return living;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // some modded entities cannot be created client side; a "?" is shown instead
        }
        return null;
    }

    private void preview(GuiGraphics g, String model, int cx, int feetY, int w, int h) {
        if (!previewOn || !available.contains(model)) {
            g.drawCenteredString(font, available.contains(model) ? "" : "?", cx, feetY - h / 2, 0x888888);
            return;
        }
        LivingEntity entity = modelDummies.computeIfAbsent(model, key -> {
            LivingEntity dummy = createDummy(EntityType.ZOMBIE);
            if (dummy != null && ysm_bridge.isYsmLoaded()) {
                ClientAssignments.set(dummy.getId(), key, "default");
            }
            return dummy;
        });
        draw(g, entity, cx, feetY, w, h);
    }

    /** Draws an entity standing still at a fixed angle, scaled to fit the box. */
    private void draw(GuiGraphics g, LivingEntity entity, int cx, int feetY, int w, int h) {
        if (entity == null) {
            g.drawCenteredString(font, "?", cx, feetY - h / 2, 0x888888);
            return;
        }
        float scale = Math.min(h / Math.max(0.5F, entity.getBbHeight() * 1.1F), w / Math.max(0.5F, entity.getBbWidth() * 1.4F));
        entity.yBodyRot = entity.yBodyRotO = 180.0F + VIEW_YAW;
        entity.setYRot(180.0F + VIEW_YAW);
        entity.yRotO = entity.yHeadRot = entity.yHeadRotO = entity.getYRot();
        entity.setXRot(0.0F);
        entity.xRotO = 0.0F;
        boolean ysm = ysm_bridge.isYsmLoaded();
        if (ysm) {
            YsmEntityRenderer.setPreview(true);
        }
        try {
            InventoryScreen.renderEntityInInventory(g, cx, feetY, Math.max(4, (int) scale),
                    new Quaternionf().rotateZ((float) Math.PI), new Quaternionf(), entity);
        } catch (RuntimeException | LinkageError exception) {
            g.drawCenteredString(font, "?", cx, feetY - h / 2, 0x888888);
        } finally {
            if (ysm) {
                YsmEntityRenderer.setPreview(false);
            }
        }
    }

    @Override
    public void removed() {
        modelDummies.values().stream().filter(Objects::nonNull).forEach(e -> ClientAssignments.remove(e.getId()));
        modelDummies.clear();
        entityDummies.clear();
        if (!selected.isEmpty()) {
            lastSelected = selected.iterator().next();
        }
        super.removed();
    }

    // ------------------------------------------------------------------ input

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) {
            return true;
        }
        setFocused(null);
        if ((button == 0 || button == 1) && over(mouseX, mouseY, SETTINGS)
                && (maxScroll(SETTINGS) == 0 || mouseX < areaX(SETTINGS) + areaW(SETTINGS) - 4)) {
            clickSetting(mouseX, mouseY, button);
            return true;
        }
        if (button != 0) {
            return false;
        }
        for (int area = 0; area < AREAS; area++) {
            if (maxScroll(area) > 0 && over(mouseX, mouseY, area) && mouseX >= areaX(area) + areaW(area) - 4) {
                dragging = area;
                drag(mouseY);
                return true;
            }
        }
        if (over(mouseX, mouseY, LIST)) {
            int i = (int) (mouseY - areaTop(LIST) + scroll[LIST]) / ROW;
            if (i < rows.size()) {
                select(i);
            }
            return true;
        }
        if (over(mouseX, mouseY, GRID)) {
            double rx = mouseX - gridLeft(), ry = mouseY - areaTop(GRID) + scroll[GRID];
            if (rx >= 0 && rx % (CARD_W + GAP) < CARD_W && ry % (CARD_H + GAP) < CARD_H && (int) rx / (CARD_W + GAP) < columns()) {
                int i = (int) ry / (CARD_H + GAP) * columns() + (int) rx / (CARD_W + GAP);
                if (i < models.size()) {
                    toggleModel(models.get(i));
                }
            }
            return true;
        }
        if (over(mouseX, mouseY, CHIPS)) {
            List<String> list = selectionModels();
            int i = (int) (mouseY - areaTop(CHIPS) + scroll[CHIPS]) / CHIP;
            if (i < list.size()) {
                if (mouseX >= areaX(CHIPS) + areaW(CHIPS) - 15) {
                    selected.forEach(id -> removeModel(id, list.get(i)));
                } else {
                    focusedModel = list.get(i);
                }
            }
            return true;
        }
        return false;
    }

    private void select(int index) {
        String id = rows.get(index).id;
        int from = -1;
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).id.equals(anchor)) {
                from = i;
            }
        }
        if (hasShiftDown() && from >= 0) {
            selected.clear();
            for (int i = Math.min(from, index); i <= Math.max(from, index); i++) {
                selected.add(rows.get(i).id);
            }
        } else {
            if (!hasControlDown()) {
                selected.clear();
                selected.add(id);
            } else if (!selected.remove(id)) {
                selected.add(id);
            }
            anchor = id;
        }
        focusedModel = null;
        scroll[CHIPS] = 0;
    }

    private void drag(double mouseY) {
        int top = areaTop(dragging), h = areaBottom(dragging) - top;
        scroll[dragging] = clamp((int) ((mouseY - top) / h * maxScroll(dragging)), 0, maxScroll(dragging));
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dx, double dy) {
        if (dragging >= 0) {
            drag(mouseY);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dx, dy);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        dragging = -1;
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        for (int area = 0; area < AREAS; area++) {
            if (over(mouseX, mouseY, area)) {
                int step = area == GRID ? CARD_H / 2 : area == LIST ? ROW * 2 : area == SETTINGS ? LINE_H * 2 : CHIP * 2;
                scroll[area] = clamp(scroll[area] - (int) (delta * step), 0, maxScroll(area));
                return true;
            }
        }
        return false;
    }

    @Override
    public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (Screen.hasControlDown() && key == 83) { // Ctrl+S
            save();
            return true;
        }
        if (Screen.isSelectAll(key) && !(getFocused() instanceof EditBox)) {
            selected.clear();
            rows.forEach(row -> selected.add(row.id));
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override
    public void tick() {
        entitySearch.tick();
        modelSearch.tick();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

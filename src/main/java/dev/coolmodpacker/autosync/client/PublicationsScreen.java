package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.GitHubStatusService;
import dev.coolmodpacker.autosync.core.publish.OwnerKeyStore;
import dev.coolmodpacker.autosync.core.publish.PublicationStore;
import dev.coolmodpacker.autosync.core.publish.SafePublication;
import dev.coolmodpacker.autosync.core.publish.SafePublicationStore;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Combined list of custom (GitHub PR) and safe publications with paging,
 * status refresh and clear owner key diagnostics.
 */
public class PublicationsScreen extends BaseScreen {

    private static final int ROW_HEIGHT = 28;

    private static final class Item {
        PublicationStore.Record record;
        SafePublication safe;
        String sortKey;

        boolean isSafe() {
            return this.safe != null
                || (this.record != null && PublicationStore.TYPE_PUBLICATION.equals(this.record.type));
        }

        String name() {
            if (this.record != null && this.record.name != null && !this.record.name.trim().isEmpty()) {
                return this.record.name.trim();
            }
            if (this.safe != null) {
                return this.safe.name;
            }
            return this.record == null || this.record.packId == null ? "Публикация" : this.record.packId;
        }

        String version() {
            if (this.record != null && this.record.version != null) {
                return this.record.version;
            }
            return this.safe == null ? "" : this.safe.version;
        }

        String packId() {
            if (this.record != null && this.record.packId != null) {
                return this.record.packId;
            }
            return this.safe == null ? "" : this.safe.id;
        }
    }

    private static final class Row {
        Item item;
        int x;
        int y;
        int width;
        int height;
    }

    private final Screen parent;
    private final State state;
    private List<Item> items = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private List<String> keyLines = new ArrayList<>();
    private int keyColor = 0xFFAA00;
    private int page;
    private int pageSize = 1;
    private int pageCount = 1;
    private int listTop;
    private int listBottom;
    private int rowWidth;
    private int rowX;
    private int pageInfoCenterX;
    private String actionStatus = "Нажмите на строку, чтобы открыть подробности.";
    private int actionColor = 0xAAAAAA;
    private boolean refreshing;

    public PublicationsScreen(Screen parent, State state) {
        super(UiText.literal("Публикации"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        this.items = loadItems(gameDir);
        this.keyLines = new ArrayList<>();
        buildKeyStatus(gameDir);

        this.rows.clear();
        int y = 24;
        y += Math.max(1, this.keyLines.size()) * 10 + 4;

        int backWidth = this.buttonWidth("Назад", 110);
        Button back = Buttons.builder(
                UiText.literal(UiText.fit(this.font, "Назад", backWidth - 8)),
                button -> ScreenUtil.setScreen(this.parent))
            .bounds(8, this.height - 26, backWidth, 18).build();
        addRenderableWidget(back);

        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add("Публикация");
        actions.add(() -> ScreenUtil.setScreen(new SafePublicationEditorScreen(this, this.state, null)));
        labels.add("Кастомная публикация");
        actions.add(() -> ScreenUtil.setScreen(new PublishFormScreen(this, this.state, false)));
        labels.add("Обновить кастомную");
        actions.add(() -> ScreenUtil.setScreen(new PublishFormScreen(this, this.state, true)));
        labels.add("Обновить статусы");
        actions.add(this::refreshStatuses);
        labels.add("Экспорт сборки");
        actions.add(() -> ScreenUtil.setScreen(new ModpackExportScreen(this, this.state)));
        labels.add("Ключ владельца");
        actions.add(() -> ScreenUtil.setScreen(new OwnerKeyScreen(this, this.state)));
        labels.add("История версий");
        actions.add(() -> ScreenUtil.setScreen(new PublicationHistoryScreen(this, this.state)));

        int available = Math.max(100, this.width - 16);
        int gap = 4;
        int btnHeight = 17;
        int x = 8;
        int rowY = y;
        for (int i = 0; i < labels.size(); i++) {
            String label = labels.get(i);
            int natural = this.font.width(label) + 10;
            int width = Math.min(available, Math.max(64, natural));
            if (x > 8 && x + width > 8 + available) {
                x = 8;
                rowY += btnHeight + 3;
            }
            int bx = x;
            int by = rowY;
            // Bind by index instead of label text because fit() may shorten labels.
            final int actionIndex = i;
            Button bound = Buttons.builder(
                    UiText.literal(UiText.fit(this.font, label, width - 8)),
                    b -> actions.get(actionIndex).run())
                .bounds(bx, by, width, btnHeight).build();
            bound.active = !(i == 3 && this.refreshing);
            addRenderableWidget(bound);
            x += width + gap;
        }
        int buttonsBottom = rowY + btnHeight;

        this.listTop = buttonsBottom + 4;
        this.listBottom = Math.max(this.listTop + ROW_HEIGHT, this.height - 56);
        this.pageSize = Math.max(1, (this.listBottom - this.listTop) / ROW_HEIGHT);
        this.pageCount = Math.max(1, (this.items.size() + this.pageSize - 1) / this.pageSize);
        if (this.page >= this.pageCount) {
            this.page = this.pageCount - 1;
        }
        if (this.page < 0) {
            this.page = 0;
        }
        this.rowWidth = Math.max(120, Math.min(430, this.width - 24));
        this.rowX = this.width / 2 - this.rowWidth / 2;

        int from = this.page * this.pageSize;
        int to = Math.min(this.items.size(), from + this.pageSize);
        for (int i = from; i < to; i++) {
            Row row = new Row();
            row.item = this.items.get(i);
            row.x = this.rowX;
            row.y = this.listTop + (i - from) * ROW_HEIGHT;
            row.width = this.rowWidth;
            row.height = ROW_HEIGHT - 2;
            this.rows.add(row);
            final Item captured = row.item;
            Button rowButton = Buttons.builder(UiText.empty(), button ->
                ScreenUtil.setScreen(new PublicationDetailsScreen(this, this.state,
                    captured.record, captured.safe)))
                .tooltip(UiText.literal("Открыть подробности публикации"))
                .bounds(row.x, row.y, row.width, row.height).build();
            addRenderableWidget(rowButton);
        }

        int navWidth = 26;
        int navY = this.height - 26;
        int nextX = this.width - 8 - navWidth;
        int prevX = nextX - 4 - navWidth;
        this.pageInfoCenterX = this.width / 2;
        if (this.pageCount > 1) {
            Button next = Buttons.builder(UiText.literal(UiText.fit(this.font, "▶", navWidth - 4)),
                button -> {
                    if (this.page + 1 < this.pageCount) {
                        this.page++;
                        this.rebuild();
                    }
                }).bounds(nextX, navY, navWidth, 18).build();
            next.active = this.page + 1 < this.pageCount;
            addRenderableWidget(next);
            Button prev = Buttons.builder(UiText.literal(UiText.fit(this.font, "◀", navWidth - 4)),
                button -> {
                    if (this.page > 0) {
                        this.page--;
                        this.rebuild();
                    }
                }).bounds(prevX, navY, navWidth, 18).build();
            prev.active = this.page > 0;
            addRenderableWidget(prev);
            int leftEdge = 8 + backWidth + 4;
            int rightEdge = prevX - 4;
            if (rightEdge > leftEdge) {
                this.pageInfoCenterX = (leftEdge + rightEdge) / 2;
            }
        }
    }

    private int buttonWidth(String label, int max) {
        return Math.min(max, Math.max(56, this.font.width(label) + 14));
    }

    private List<Item> loadItems(Path gameDir) {
        List<PublicationStore.Record> records = PublicationStore.load(gameDir);
        List<SafePublication> safeList = SafePublicationStore.loadAll(gameDir);
        Map<String, SafePublication> safeById = new LinkedHashMap<>();
        for (SafePublication safe : safeList) {
            if (safe != null && safe.id != null && !safe.id.trim().isEmpty()) {
                safeById.put(safe.id.trim(), safe);
            }
        }
        Map<String, Item> combined = new LinkedHashMap<>();
        for (PublicationStore.Record record : records) {
            if (record == null) {
                continue;
            }
            PublicationStore.normalize(record);
            String id = record.safePublicationId != null && !record.safePublicationId.trim().isEmpty()
                ? record.safePublicationId.trim() : record.packId;
            if (PublicationStore.TYPE_PUBLICATION.equals(record.type)) {
                SafePublication safe = id == null ? null : safeById.get(id);
                Item item = new Item();
                item.record = record;
                item.safe = safe;
                item.sortKey = safe != null && safe.updatedAt != null ? safe.updatedAt
                    : (record.createdAt == null ? "" : record.createdAt);
                combined.put("safe:" + (id == null ? "" : id), item);
            } else {
                Item item = new Item();
                item.record = record;
                item.safe = null;
                item.sortKey = record.createdAt == null ? "" : record.createdAt;
                combined.put("custom:" + record.packId + ":" + record.version + ":"
                    + record.prNumber, item);
            }
        }
        for (SafePublication safe : safeList) {
            if (safe == null || safe.id == null) {
                continue;
            }
            String key = "safe:" + safe.id.trim();
            if (combined.containsKey(key)) {
                continue;
            }
            PublicationStore.Record record = new PublicationStore.Record();
            record.type = PublicationStore.TYPE_PUBLICATION;
            record.packId = safe.id;
            record.safePublicationId = safe.id;
            record.name = safe.name;
            record.version = safe.version;
            record.status = "saved";
            record.modCount = safe.modCount();
            record.createdAt = safe.createdAt;
            Item item = new Item();
            item.record = record;
            item.safe = safe;
            item.sortKey = safe.updatedAt == null ? safe.createdAt : safe.updatedAt;
            combined.put(key, item);
        }
        List<Item> result = new ArrayList<>(combined.values());
        Collections.sort(result, new Comparator<Item>() {
            @Override
            public int compare(Item first, Item second) {
                String a = first.sortKey == null ? "" : first.sortKey;
                String b = second.sortKey == null ? "" : second.sortKey;
                return b.compareTo(a);
            }
        });
        return result;
    }

    private void buildKeyStatus(Path gameDir) {
        boolean hasKey = OwnerKeyStore.hasOwnerKey(gameDir);
        if (!hasKey) {
            this.keyColor = 0xFFFF55;
            this.keyLines = UiText.wrap(this.font,
                "Ключ владельца не создан. Он появится при первой кастомной публикации. "
                    + "Безопасной публикации ключ не нужен.",
                Math.max(80, this.width - 24));
            if (this.keyLines.isEmpty()) {
                this.keyLines.add("Ключ владельца не создан.");
            }
            return;
        }
        try {
            long size = Files.size(OwnerKeyStore.keyPath(gameDir));
            PackService.KeyFile key = OwnerKeyStore.readKeyJson(gameDir);
            if (size <= 0) {
                throw new IllegalStateException("autosync-owner.key пуст");
            }
            if (key == null || blank(key.keyId) || blank(key.publicKey) || blank(key.keyId)) {
                throw new IllegalStateException("key.json отсутствует или повреждён");
            }
            PackService.ProofFile proof = OwnerKeyStore.readProof(gameDir);
            if (proof != null && !blank(proof.packId) && !blank(key.packId)
                && !proof.packId.equals(key.packId)) {
                throw new IllegalStateException("proof.json относится к другой сборке");
            }
            StringBuilder text = new StringBuilder();
            text.append("Ключ владельца исправен: keyId ").append(key.keyId);
            if (!blank(key.packId)) {
                text.append(" • сборка ").append(key.packId);
            }
            if (proof == null) {
                text.append(" • proof.json ещё не создан");
            }
            this.keyColor = 0x55FF55;
            this.keyLines = UiText.wrap(this.font, text.toString(),
                Math.max(80, this.width - 24));
        } catch (Exception exception) {
            this.keyColor = 0xFF5555;
            this.keyLines = UiText.wrap(this.font,
                "Ошибка ключа владельца: " + message(exception)
                    + ". Проверьте autosync-owner.key и key.json в папке сборки.",
                Math.max(80, this.width - 24));
        }
        if (this.keyLines.isEmpty()) {
            this.keyLines.add("Ключ владельца проверен.");
        }
    }

    private void refreshStatuses() {
        if (this.refreshing) {
            return;
        }
        this.refreshing = true;
        this.actionStatus = "Проверка статусов PR...";
        this.actionColor = 0xFFFF55;
        this.rebuild();
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        Thread thread = new Thread(() -> {
            String token = null;
            List<String> warnings = new ArrayList<>();
            try {
                token = PublicationStore.loadToken(gameDir);
            } catch (Exception exception) {
                warnings.add("Не удалось прочитать github.token: " + message(exception));
            }
            GitHubStatusService.RefreshResult result = GitHubStatusService.refreshAll(gameDir, token,
                (text, done, total) -> {
                    this.actionStatus = text;
                });
            warnings.addAll(result.warnings);
            final String finalStatus;
            final int color;
            if (warnings.isEmpty()) {
                finalStatus = "Статусы PR обновлены: проверено " + result.checked + ".";
                color = 0x55FF55;
            } else {
                finalStatus = "Статусы обновлены: " + result.checked + " • "
                    + warnings.get(0) + (warnings.size() > 1 ? " • ещё " + (warnings.size() - 1) : "");
                color = 0xFFFF55;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    this.refreshing = false;
                    this.actionStatus = finalStatus;
                    this.actionColor = color;
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuild();
                    }
                });
            }
        }, "AutoSync-pr-status");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int maxWidth = Math.max(80, this.width - 20);
        graphics.centeredText(this.font, UiText.fit(this.font, "ПУБЛИКАЦИИ", maxWidth),
            this.width / 2, 10, 0xFFFFFF);
        int y = 24;
        for (String line : this.keyLines) {
            graphics.centeredText(this.font, UiText.fit(this.font, line, maxWidth),
                this.width / 2, y, this.keyColor);
            y += 10;
        }
        if (this.items.isEmpty()) {
            int emptyY = this.listTop + 10;
            if (emptyY < this.listBottom) {
                graphics.centeredText(this.font,
                    UiText.fit(this.font, "Пока нет публикаций. Начните с «Публикация» или «Кастомная публикация».",
                        maxWidth),
                    this.width / 2, emptyY, 0xAAAAAA);
            }
        }
        for (Row row : this.rows) {
            Item item = row.item;
            String type = item.isSafe() ? "Публикация" : "Кастомная";
            String state = statusLabel(item.record == null ? null : item.record.status, item.isSafe());
            String line1 = type + " • " + item.name() + " " + safe(item.version())
                + " • " + state;
            graphics.text(this.font, UiText.fit(this.font, line1, row.width - 12),
                row.x + 6, row.y + 4, 0xFFFFFF, false);
            String line2;
            int color = 0xAAAAAA;
            if (item.isSafe()) {
                int mods = item.safe != null ? item.safe.modCount()
                    : (item.record == null ? 0 : item.record.modCount);
                line2 = "ID: " + item.packId() + " • модов: " + mods;
                if (item.record != null && !blank(item.record.exportedAt)) {
                    line2 += " • экспорт: " + safe(item.record.exportFormat);
                } else {
                    line2 += " • ещё не экспортировалась";
                }
            } else {
                PublicationStore.Record record = item.record;
                if (record != null && !blank(record.statusReason)) {
                    line2 = "Причина: " + record.statusReason;
                    if ("closed".equalsIgnoreCase(record.status)) {
                        color = 0xFF7777;
                    }
                } else if (record != null && !blank(record.prUrl)) {
                    line2 = "ID: " + item.packId() + " • PR #" + record.prNumber
                        + " • " + record.prUrl;
                } else {
                    line2 = "ID: " + item.packId() + " • PR #" + (record == null ? 0 : record.prNumber);
                }
            }
            graphics.text(this.font, UiText.fit(this.font, line2, row.width - 12),
                row.x + 6, row.y + 14, color, false);
        }
        if (this.pageCount > 1) {
            String info = "Стр. " + (this.page + 1) + "/" + this.pageCount;
            graphics.centeredText(this.font, UiText.fit(this.font, info,
                    Math.max(40, this.width / 2)),
                this.pageInfoCenterX, this.height - 21, 0xFFCCCCCC);
        }
        int hintY = Math.max(this.listBottom + 2, this.height - 42);
        if (hintY + 10 > this.height - 28) {
            hintY = this.height - 38;
        }
        graphics.centeredText(this.font, UiText.fit(this.font, this.actionStatus, maxWidth),
            this.width / 2, hintY, this.actionColor);
    }

    private static String statusLabel(String status, boolean safeType) {
        String value = status == null ? "" : status.trim().toLowerCase(Locale.ROOT);
        if (value.isEmpty()) {
            return safeType ? "сохранено" : "открыт";
        }
        if (value.contains("merge") || value.contains("принят")) {
            return "принят";
        }
        if (value.contains("closed") || value.contains("закрыт") || value.contains("отклон")) {
            return "закрыт";
        }
        if (value.contains("open") || value.contains("открыт")) {
            return "открыт";
        }
        if (value.contains("export") || value.contains("экспорт")) {
            return "экспортировано";
        }
        if (value.contains("saved") || value.contains("сохран")) {
            return "сохранено";
        }
        return status;
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }

    private static String safe(String value) {
        return value == null ? "" : value.trim();
    }

    private static String message(Exception exception) {
        String text = exception.getMessage();
        return text == null || text.trim().isEmpty()
            ? exception.getClass().getSimpleName() : text;
    }

    @Override
    public void onClose() {
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}

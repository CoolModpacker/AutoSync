package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.OwnerKeyStore;
import dev.coolmodpacker.autosync.core.publish.PackSigner;
import dev.coolmodpacker.autosync.core.publish.PublicationStore;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class PublicationsScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private String keyStatus = "Проверка ключа...";
    private List<PublicationStore.Record> records = new ArrayList<>();
    private int page;

    public PublicationsScreen(Screen parent, State state) {
        super(UiText.literal("Публикации"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        int gap = 4;
        int width = Math.min(160, (this.width - 40 - gap) / 2);
        int left = this.width / 2 - width - gap / 2;
        int y = 32;
        addRenderableWidget(Buttons.builder(UiText.literal("Опубликовать новую"), button ->
            ScreenUtil.setScreen(new PublishFormScreen(this, this.state, false)))
            .bounds(left, y, width, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Обновить опубликованную"), button ->
            ScreenUtil.setScreen(new PublishFormScreen(this, this.state, true)))
            .bounds(left + width + gap, y, width, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("История версий"), button ->
            ScreenUtil.setScreen(new PublicationHistoryScreen(this, this.state)))
            .bounds(left, y + 24, width, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Ключ владельца"), button ->
            ScreenUtil.setScreen(new OwnerKeyScreen(this, this.state)))
            .bounds(left + width + gap, y + 24, width, 20).build());

        int bottom = this.height - 28;
        int bottomWidth = Math.min(160, (this.width - 40 - gap) / 2);
        int bottomLeft = this.width / 2 - (bottomWidth * 2 + gap) / 2;
        addRenderableWidget(Buttons.builder(UiText.literal("Экспорт .mrpack"), button ->
            ScreenUtil.setScreen(new ModpackExportScreen(this, this.state)))
            .tooltip(UiText.literal("Экспортировать текущую сборку в .mrpack"))
            .bounds(bottomLeft, bottom, bottomWidth, 20).build());
        addRenderableWidget(Buttons.builder(UiText.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(bottomLeft + bottomWidth + gap, bottom, bottomWidth, 20).build());

        refresh();
    }

    private void refresh() {
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        this.records = PublicationStore.load(gameDir);
        boolean hasKey = OwnerKeyStore.hasOwnerKey(gameDir);
        if (!hasKey) {
            this.keyStatus = "Ключ владельца не создан. Он появится при первой публикации.";
            return;
        }
        try {
            PackService.KeyFile key = OwnerKeyStore.readKeyJson(gameDir);
            this.keyStatus = key == null
                ? "Есть autosync-owner.key, но нет key.json."
                : "Ключ на месте: " + key.keyId + ". Проверка подписи — в «Ключ владельца».";
        } catch (Exception exception) {
            this.keyStatus = "Ключ на месте, key.json не читается: " + exception.getMessage();
        }
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "ПУБЛИКАЦИИ", this.width / 2, 14, 0xFFFFFF);
        graphics.centeredText(this.font, UiText.shortText(this.keyStatus, 78),
            this.width / 2, 82, this.keyStatus.startsWith("Ключ на месте, подпись") ? 0x55FF55 : 0xFFCC77);
        graphics.text(this.font, "Мои публикации:", 20, 104, 0xFFE0E0E0, false);
        int y = 118;
        if (this.records.isEmpty()) {
            graphics.text(this.font, "Пока нет отправленных публикаций.", 20, y, 0xFF888888, false);
        } else {
            for (int i = 0; i < Math.min(4, this.records.size()); i++) {
                PublicationStore.Record record = this.records.get(i);
                String line = record.packId + " " + record.version + " • PR #" + record.prNumber
                    + " • " + record.status;
                graphics.text(this.font, UiText.shortText(line, 82), 20, y, 0xFFDDDDDD, false);
                y += 11;
                if (record.prUrl != null) {
                    graphics.text(this.font, UiText.shortText(record.prUrl, 88), 24, y, 0xFF77AAFF, false);
                    y += 11;
                }
            }
        }
        graphics.centeredText(this.font, "Первая публикация создаёт ключ. Обновление требует тот же ключ.",
            this.width / 2, this.height - 46, 0xFF888888);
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

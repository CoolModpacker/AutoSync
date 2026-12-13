package dev.coolmodpacker.autosync.client;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.List;

public class ImageScreen extends BaseScreen {

    private final Screen parent;
    private final String title;
    private final List<String> urls;
    private int index;

    public ImageScreen(Screen parent, String title, List<String> urls, int index) {
        super(Component.literal(title));
        this.parent = parent;
        this.title = title;
        this.urls = urls;
        this.index = Math.max(0, Math.min(index, urls.size() - 1));
    }

    @Override
    protected void init() {
        int gap = 4;
        int width = Math.min(120, (this.width - 30) / 3);
        int total = width * 3 + gap * 2;
        int left = this.width / 2 - total / 2;
        int y = this.height - 28;
        Button previous = Buttons.builder(Component.literal("Назад"), button -> {
            if (this.index > 0) {
                this.index--;
                this.rebuildWidgets();
            }
        }).bounds(left, y, width, 20).build();
        previous.active = this.index > 0;
        addRenderableWidget(previous);
        Button close = Buttons.builder(Component.literal("Закрыть"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(left + width + gap, y, width, 20).build();
        addRenderableWidget(close);
        Button next = Buttons.builder(Component.literal("Далее"), button -> {
            if (this.index + 1 < this.urls.size()) {
                this.index++;
                this.rebuildWidgets();
            }
        }).bounds(left + (width + gap) * 2, y, width, 20).build();
        next.active = this.index + 1 < this.urls.size();
        addRenderableWidget(next);
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, UiText.shortText(this.title + " — изображение "
            + (this.index + 1) + " из " + this.urls.size(), 60), this.width / 2, 14, 0xFFFFFF);
        if (this.urls.isEmpty()) {
            return;
        }
        String url = this.urls.get(this.index);
        boolean banner = this.index == 0;
        long limit = banner ? PackIcons.MAX_BANNER : PackIcons.MAX_SCREENSHOT;
        Object image = PackIcons.getWithLimit(url, limit);
        int maxWidth = this.width - 40;
        int maxHeight = this.height - 90;
        if (image != null) {
            float scale = Math.min(maxWidth / 256.0F, maxHeight / 144.0F);
            int width = Math.max(64, (int) (256 * scale));
            int height = Math.max(36, (int) (144 * scale));
            int x = this.width / 2 - width / 2;
            int y = 32 + (maxHeight - height) / 2;
            graphics.image(image, x, y, width, height);
        } else {
            graphics.centeredText(this.font, "Загрузка изображения...",
                this.width / 2, this.height / 2, 0xFFAAAAAA);
        }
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

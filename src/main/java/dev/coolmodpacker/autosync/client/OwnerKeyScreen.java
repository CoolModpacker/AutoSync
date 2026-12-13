package dev.coolmodpacker.autosync.client;

import dev.coolmodpacker.autosync.core.PackService;
import dev.coolmodpacker.autosync.core.State;
import dev.coolmodpacker.autosync.core.publish.OwnerKeyStore;
import dev.coolmodpacker.autosync.core.publish.PackSigner;
import dev.coolmodpacker.autosync.platform.PlatformHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Shows the state of the per-pack owner key. The private key stays in the
 * game folder; key.json is the public part. Recovery is performed by
 * CoolModpacker with the offline escrow key after contact verification.
 */
public class OwnerKeyScreen extends BaseScreen {

    private final Screen parent;
    private final State state;
    private String keyId;
    private String packId;
    private String contact;
    private String status = "Ключ не найден. Он создаётся при первой публикации.";
    private boolean hasKey;
    private boolean verifying;
    private List<String> lines = new ArrayList<>();

    public OwnerKeyScreen(Screen parent, State state) {
        super(Component.literal("Ключ владельца"));
        this.parent = parent;
        this.state = state;
    }

    @Override
    protected void init() {
        refresh();
        int gap = 4;
        int width = Math.min(150, (this.width - 40 - gap) / 2);
        int left = this.width / 2 - width - gap / 2;
        int y = this.height - 52;
        Button verify = Buttons.builder(Component.literal("Проверить подпись"), button -> verify())
            .bounds(left, y, width, 20).build();
        verify.active = this.hasKey && !this.verifying;
        addRenderableWidget(verify);
        Button copy = Buttons.builder(Component.literal("Скопировать keyId"), button -> copy())
            .bounds(left + width + gap, y, width, 20).build();
        copy.active = this.keyId != null;
        addRenderableWidget(copy);
        addRenderableWidget(Buttons.builder(Component.literal("Назад"), button ->
            ScreenUtil.setScreen(this.parent))
            .bounds(this.width / 2 - 80, this.height - 28, 160, 20).build());
    }

    private void refresh() {
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        this.hasKey = OwnerKeyStore.hasOwnerKey(gameDir);
        try {
            PackService.KeyFile key = OwnerKeyStore.readKeyJson(gameDir);
            if (key != null) {
                this.keyId = key.keyId;
                this.packId = key.packId;
                this.contact = key.contact;
                this.status = "key.json найден";
            } else if (this.hasKey) {
                this.status = "Есть autosync-owner.key, но нет key.json.";
            }
        } catch (Exception exception) {
            this.status = "Не удалось прочитать key.json: " + message(exception);
        }
    }

    private void verify() {
        if (this.verifying) {
            return;
        }
        this.verifying = true;
        this.status = "Проверка подписи и файлов...";
        this.lines = new ArrayList<>();
        this.rebuildWidgets();
        Path gameDir = PlatformHelper.getInstance().getGameDir();
        Thread thread = new Thread(() -> {
            PackSigner.VerifyResult result;
            try {
                result = PackSigner.verify(gameDir);
            } catch (Exception exception) {
                result = new PackSigner.VerifyResult();
                result.message = message(exception);
            }
            PackSigner.VerifyResult finalResult = result;
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft != null) {
                minecraft.execute(() -> {
                    this.verifying = false;
                    this.status = finalResult.ok ? "Подпись и файлы проверены" : "Проверка не пройдена";
                    this.lines.add(finalResult.message);
                    if (ScreenUtil.currentScreen() == this) {
                        this.rebuildWidgets();
                    }
                });
            }
        }, "AutoSync-key-verify");
        thread.setDaemon(true);
        thread.start();
    }

    private void copy() {
        if (this.keyId == null) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft != null) {
            minecraft.keyboardHandler.setClipboard(this.keyId);
            this.status = "keyId скопирован в буфер обмена";
        }
    }

    @Override
    protected void renderContent(UiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        graphics.centeredText(this.font, "КЛЮЧ ВЛАДЕЛЬЦА", this.width / 2, 14, 0xFFFFFF);
        graphics.centeredText(this.font, "Один ключ RSA-3072 на сборку", this.width / 2, 27, 0xFFAAAAAA);
        graphics.text(this.font, "Сборка: " + (this.packId == null ? "не определена" : this.packId),
            20, 48, 0xFFE0E0E0, false);
        graphics.text(this.font, "Контакт: " + (this.contact == null ? "не указан" : this.contact),
            20, 60, 0xFFAAAAAA, false);
        int y = 76;
        if (this.keyId != null) {
            graphics.text(this.font, "keyId:", 20, y, 0xFFAAAAAA, false);
            for (String line : UiText.wrap(this.keyId, 74)) {
                graphics.text(this.font, line, 20, y + 11, 0xFF9FD3FF, false);
                y += 11;
            }
            y += 8;
        }
        graphics.text(this.font, UiText.shortText(this.status, 84), 20, y, 0xFFFFCC77, false);
        y += 14;
        for (String line : this.lines) {
            for (String wrapped : UiText.wrap(line, 84)) {
                if (y > this.height - 70) {
                    break;
                }
                graphics.text(this.font, wrapped, 20, y, 0xFFDDDDDD, false);
                y += 10;
            }
        }
        graphics.text(this.font, "autosync-owner.key хранится локально и зашифрован паролем.",
            20, this.height - 44, 0xFF888888, false);
        graphics.text(this.font, "key.json, proof.json и escrow.bin публикуются вместе со сборкой.",
            20, this.height - 34, 0xFF888888, false);
        graphics.text(this.font, "Восстановление — через CoolModpacker после проверки контакта.",
            20, this.height - 24, 0xFF888888, false);
    }

    @Override
    public void onClose() {
        ScreenUtil.setScreen(this.parent);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private static String message(Exception exception) {
        return exception.getMessage() == null ? exception.getClass().getSimpleName() : exception.getMessage();
    }
}

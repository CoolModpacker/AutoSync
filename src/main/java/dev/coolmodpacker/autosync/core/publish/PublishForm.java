package dev.coolmodpacker.autosync.core.publish;

import java.util.ArrayList;
import java.util.List;

public final class PublishForm {

    public String id;
    public String name;
    public String version;
    public String description = "";
    public String author;
    public String contact;
    public String license = "";
    public String icon = "";
    public String banner = "";
    public List<String> screenshots = new ArrayList<>();
    public List<String> minecraft = new ArrayList<>();
    public List<String> loaders = new ArrayList<>();

    public List<String> validate() {
        List<String> errors = new ArrayList<>();
        if (id == null || !id.matches("[a-z0-9][a-z0-9-]{1,63}")) {
            errors.add("ID: 2–64 символа, строчные латинские буквы, цифры и дефис");
        }
        if (name == null || name.trim().isEmpty() || name.length() > 80) {
            errors.add("Название: от 1 до 80 символов");
        }
        if (version == null || !version.matches("[0-9A-Za-z][0-9A-Za-z._+-]{0,31}")) {
            errors.add("Версия: до 32 символов, буквы, цифры, точка, дефис, плюс");
        }
        if (contact == null || contact.trim().isEmpty() || contact.length() > 200) {
            errors.add("Контакт обязателен: Discord, почта или другой способ связи");
        }
        if (author == null || author.trim().isEmpty()) {
            errors.add("Укажите имя автора");
        }
        if (description != null && description.length() > 4000) {
            errors.add("Описание: не более 4000 символов");
        }
        return errors;
    }
}

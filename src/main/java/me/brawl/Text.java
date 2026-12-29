package me.brawl;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;

final class Text {
    private Text() {}

    static Component plain(String s, NamedTextColor color) {
        return Component.text(s, color).decoration(TextDecoration.ITALIC, false);
    }

    /** Wraps a description into item lore lines of about 36 characters. */
    static List<Component> wrap(String... paragraphs) {
        List<Component> out = new ArrayList<>();
        for (String paragraph : paragraphs) {
            StringBuilder line = new StringBuilder();
            for (String word : paragraph.split(" ")) {
                if (line.length() > 0 && line.length() + word.length() > 36) {
                    out.add(plain(line.toString().trim(), NamedTextColor.GRAY));
                    line.setLength(0);
                }
                line.append(word).append(' ');
            }
            out.add(plain(line.toString().trim(), NamedTextColor.GRAY));
        }
        return out;
    }
}

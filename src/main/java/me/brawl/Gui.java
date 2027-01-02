package me.brawl;

import java.util.ArrayList;
import java.util.List;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.command.*;
import org.bukkit.entity.Player;

/** Button menus in the style of Minecraft's own settings screens. */
public class Gui implements CommandExecutor {
    private final BrawlPlugin plugin;

    Gui(BrawlPlugin plugin) { this.plugin = plugin; }

    private static ActionButton button(Component label, Component tip, String command) {
        return ActionButton.builder(label).tooltip(tip).width(160)
                .action(DialogAction.staticAction(ClickEvent.runCommand(command))).build();
    }

    private static ActionButton entry(String icon, NamedTextColor color, String name, String tip, String command) {
        return button(Component.text(icon + " ", color).append(Component.text(name, NamedTextColor.WHITE)),
                Component.text(tip, NamedTextColor.GRAY), command);
    }

    private static void show(Player p, String title, String subtitle, List<ActionButton> buttons, int columns) {
        Component heading = Component.text(title, NamedTextColor.AQUA, TextDecoration.BOLD);
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(heading)
                        .body(List.of(DialogBody.plainMessage(Component.text(subtitle, NamedTextColor.GRAY))))
                        .build())
                .type(DialogType.multiAction(buttons)
                        .columns(columns)
                        .exitAction(ActionButton.builder(Component.text("Close", NamedTextColor.RED)).width(160).build())
                        .build()));
        p.showDialog(dialog);
    }

    void main(Player p) {
        Element e = plugin.element(p);
        Weapon w = plugin.weapons.weapon(p);
        String who = "Element: " + (e == null ? "none" : e.title) + "   Weapon: " + (w == null ? "none" : w.title)
                + "   Level: " + plugin.progress.points(p) + "/" + Progress.MAX_POINTS;
        List<ActionButton> list = new ArrayList<>();
        list.add(entry("\u2726", NamedTextColor.LIGHT_PURPLE, "Element", "Choose or view your element", "/brawl select"));
        list.add(entry("\u2694", NamedTextColor.GOLD, "Weapon", "Choose your weapon trait", "/brawl weapon"));
        list.add(entry("\u2605", NamedTextColor.YELLOW, "Skill Tree", "See what your level unlocks", "/skilltree"));
        list.add(entry("\u270e", NamedTextColor.AQUA, "Recipes", "Crafting recipes", "/recipe"));
        list.add(entry("\u2620", NamedTextColor.DARK_PURPLE, "Mythics", "Mythic and epic items", "/mythics"));
        list.add(entry("$", NamedTextColor.GREEN, "Balance", "Your money", "/balance"));
        list.add(entry("\u2691", NamedTextColor.RED, "Bounties", "Who has a price on their head", "/bounty list"));
        list.add(entry("\u2139", NamedTextColor.WHITE, "My Powers", "What your abilities do", "/brawl info"));
        show(p, "ELEMENTAL SMP", who, list, 2);
    }

    void weapons(Player p, boolean second) {
        List<ActionButton> list = new ArrayList<>();
        for (Weapon w : Weapon.values()) {
            if (plugin.settings.get("w." + w.name() + ".enabled") == 0) continue;
            Component icon = Component.text(String.valueOf((char) (0xE400 + w.ordinal())), NamedTextColor.WHITE).font(Key.key("brawl", "hud"));
            Component label = Component.empty().append(icon).append(Component.text("  " + w.title, NamedTextColor.GOLD));
            Component tip = Component.text("Passive: " + w.passive, NamedTextColor.GRAY).appendNewline()
                    .append(Component.text("Active: " + w.active, NamedTextColor.YELLOW));
            list.add(button(label, tip, "/brawl pick " + w.name() + (second ? " second" : "")));
        }
        show(p, second ? "DRAGON EGG" : "CHOOSE YOUR WEAPON", "Hover a button to read what it does.", list, 2);
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (sender instanceof Player p) main(p);
        return true;
    }
}

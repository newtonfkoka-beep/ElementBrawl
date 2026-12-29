package me.brawl;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

/** Layout: passives left, actives right, element bar along the bottom. */
public class Menu implements InventoryHolder {
    public static final int SELECT = 31;
    static final List<Integer> BAR = List.of(38, 39, 40, 41, 42, 47, 48, 49, 50, 51);
    public final Element shown;
    private final Inventory inv;

    private Menu(Element e) {
        shown = e;
        inv = Bukkit.createInventory(this, 54, Component.text("Choose your element: " + e.title));
        inv.setItem(4, item(e.icon, e.name(), e.title, e, List.of("Weak to: " + (e.weakTo() == null ? "nothing" : e.weakTo().title))));
        for (int i = 0; i < 2; i++)
            inv.setItem(11 + i * 9, described(Material.PAPER, e.name() + "_p" + (i + 1), "Passive: ", e.passives[i], e, null));
        for (int i = 0; i < 3; i++)
            inv.setItem(15 + i * 9, described(Material.AMETHYST_SHARD, e.name() + "_a" + (i + 1), "/power " + (i + 1) + ": ", e.actives[i], e, "Cooldown: " + e.cooldowns[i] + "s"));
        inv.setItem(SELECT, item(Material.LIME_CONCRETE, null, "Select " + e.title, e, List.of("Click to use this element")));
        for (Element o : Element.values())
            inv.setItem(BAR.get(o.ordinal()), item(o.icon, o.name(), o.title, o, List.of("Click to preview")));
    }

    private static ItemStack described(Material m, String model, String prefix, String data, Element e, String extra) {
        String[] parts = data.split("\\|");
        List<String> lore = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : parts[1].split(" ")) {
            if (line.length() + word.length() > 32) { lore.add(line.toString().trim()); line.setLength(0); }
            line.append(word).append(' ');
        }
        lore.add(line.toString().trim());
        if (extra != null) lore.add(extra);
        return item(m, model, prefix + parts[0], e, lore);
    }

    private static ItemStack item(Material m, String model, String name, Element e, List<String> lore) {
        ItemStack stack = new ItemStack(m);
        var meta = stack.getItemMeta();
        meta.displayName(Component.text(name, e.color).decoration(TextDecoration.ITALIC, false));
        meta.lore(lore.stream().map(s -> (Component) Component.text(s, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)).toList());
        if (model != null) meta.setItemModel(new org.bukkit.NamespacedKey("brawl", model.toLowerCase(java.util.Locale.ROOT)));
        stack.setItemMeta(meta);
        return stack;
    }

    public static void open(Player p, Element e) { p.openInventory(new Menu(e).inv); }

    @Override public Inventory getInventory() { return inv; }
}

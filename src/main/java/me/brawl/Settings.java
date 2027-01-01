package me.brawl;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.*;

/** config.yml plus an op-only in-game editor (/brawlconfig). */
public class Settings implements Listener, CommandExecutor {
    private record Option(String key, String label, int def, int step, int min, int max) {}
    private static class Page implements InventoryHolder {
        final String name;
        Inventory inv;
        final Map<Integer, String> links = new HashMap<>();
        final Map<Integer, Option> options = new HashMap<>();
        Page(String name) { this.name = name; }
        public Inventory getInventory() { return inv; }
    }

    private final BrawlPlugin plugin;
    private final Map<String, Option> options = new LinkedHashMap<>();

    Settings(BrawlPlugin plugin) {
        this.plugin = plugin;
        add("g.start", "Starting skill level", 2, 1, 0, 5);
        add("g.critchance", "Vampirio crit chance %", 25, 5, 0, 100);
        add("g.critchance_agh", "Crit chance with Aghanim %", 35, 5, 0, 100);
        add("g.critdamage", "Crit damage %", 150, 10, 100, 500);
        add("g.critdamage_agh", "Crit damage with Aghanim %", 200, 10, 100, 500);
        for (Weapon w : Weapon.values()) {
            String k = "w." + w.name() + ".";
            add(k + "enabled", "Enabled (1 yes, 0 no)", 1, 1, 0, 1);
            add(k + "damage", "Normal hit damage %", 100, 10, 0, 500);
            add(k + "active", "Ability damage %", 100, 10, 0, 500);
            add(k + "cooldown", "Ability cooldown (seconds)", 60, 5, 0, 600);
            add(k + "hits", "Hits needed to charge", w.hits, 1, 1, 50);
        }
        for (Element e : Element.values()) {
            add("e." + e.name() + ".damage", "Ability damage %", 100, 10, 0, 500);
            add("e." + e.name() + ".cooldown", "Cooldown %", 100, 10, 0, 500);
        }
    }

    private void add(String key, String label, int def, int step, int min, int max) {
        options.put(key, new Option(key, label, def, step, min, max));
    }

    int get(String key) { return plugin.getConfig().getInt(key, options.get(key).def()); }

    private void item(Page page, int slot, Material m, String name, String... lore) {
        ItemStack s = new ItemStack(m);
        var meta = s.getItemMeta();
        meta.displayName(Text.plain(name, NamedTextColor.YELLOW));
        meta.lore(Text.wrap(lore));
        s.setItemMeta(meta);
        page.inv.setItem(slot, s);
    }

    private void open(Player p, String name) {
        Page page = new Page(name);
        page.inv = Bukkit.createInventory(page, 27, Component.text("Brawl config: " + name));
        if (name.equals("main")) {
            item(page, 11, Material.NETHERITE_SWORD, "Weapons", "Damage, cooldowns, charge");
            item(page, 13, Material.NETHER_STAR, "Elements", "Damage and cooldowns");
            item(page, 15, Material.COMPARATOR, "General", "Skill level and crits");
            page.links.put(11, "weapons");
            page.links.put(13, "elements");
            page.links.put(15, "g.");
        } else if (name.equals("weapons")) {
            for (Weapon w : Weapon.values()) { item(page, w.ordinal(), w.icon, w.title); page.links.put(w.ordinal(), "w." + w.name() + "."); }
        } else if (name.equals("elements")) {
            for (Element e : Element.values()) { item(page, e.ordinal(), e.icon, e.title); page.links.put(e.ordinal(), "e." + e.name() + "."); }
        } else {
            int slot = 0;
            for (Option o : options.values())
                if (o.key().startsWith(name)) {
                    item(page, slot, Material.PAPER, o.label() + ": " + get(o.key()),
                            "Left click +" + o.step() + ", right click -" + o.step() + ". Shift for 5x.");
                    page.options.put(slot++, o);
                }
        }
        if (!name.equals("main")) { item(page, 22, Material.ARROW, "Back"); page.links.put(22, "main"); }
        p.openInventory(page.inv);
    }

    @EventHandler public void click(InventoryClickEvent ev) {
        if (!(ev.getView().getTopInventory().getHolder() instanceof Page page)) return;
        ev.setCancelled(true);
        Player p = (Player) ev.getWhoClicked();
        if (!p.isOp()) return;
        int slot = ev.getRawSlot();
        Option o = page.options.get(slot);
        String next = page.links.get(slot);
        if (o != null) {
            int change = o.step() * (ev.isShiftClick() ? 5 : 1) * (ev.isRightClick() ? -1 : 1);
            plugin.getConfig().set(o.key(), Math.max(o.min(), Math.min(o.max(), get(o.key()) + change)));
            plugin.saveConfig();
            next = page.name;
        }
        if (next == null) return;
        String target = next;
        Bukkit.getScheduler().runTask(plugin, () -> open(p, target));
    }

    @EventHandler public void drag(InventoryDragEvent ev) {
        if (ev.getView().getTopInventory().getHolder() instanceof Page) ev.setCancelled(true);
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p) || !p.isOp()) { sender.sendMessage("Ops only."); return true; }
        open(p, "main");
        return true;
    }
}

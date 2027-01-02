package me.brawl;

import java.io.File;
import java.io.IOException;
import java.util.*;
import io.papermc.paper.scoreboard.numbers.NumberFormat;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scoreboard.*;

/** Money, sidebar, shop, bounties and point withdrawal. */
public class Economy implements Listener, CommandExecutor {
    private record Offer(ItemStack item, long price) {}
    private static class Shop implements InventoryHolder {
        Inventory inv;
        final Map<Integer, Offer> offers = new HashMap<>();
        final Map<Integer, String> links = new HashMap<>();
        public Inventory getInventory() { return inv; }
    }

    private final BrawlPlugin plugin;
    private final NamespacedKey money;
    private final Map<UUID, Scoreboard> boards = new HashMap<>();
    private final File file;
    private final YamlConfiguration bounties;

    Economy(BrawlPlugin plugin) {
        this.plugin = plugin;
        money = new NamespacedKey(plugin, "money");
        file = new File(plugin.getDataFolder(), "bounties.yml");
        bounties = YamlConfiguration.loadConfiguration(file);
    }

    long balance(Player p) { return p.getPersistentDataContainer().getOrDefault(money, PersistentDataType.LONG, 0L); }
    void add(Player p, long amount) { p.getPersistentDataContainer().set(money, PersistentDataType.LONG, balance(p) + amount); }

    static void give(Player p, ItemStack item) {
        p.getInventory().addItem(item).values().forEach(left -> p.getWorld().dropItemNaturally(p.getLocation(), left));
    }

    private static long number(String s) {
        try { long n = Long.parseLong(s); return n > 0 && n <= 1_000_000_000L ? n : -1; } catch (NumberFormatException e) { return -1; }
    }

    void sidebar(Player p) {
        Scoreboard board = boards.computeIfAbsent(p.getUniqueId(), k -> Bukkit.getScoreboardManager().getNewScoreboard());
        Objective o = board.getObjective("brawl");
        if (o == null) {
            o = board.registerNewObjective("brawl", Criteria.DUMMY, Component.text("\u2726 ELEMENTAL SMP \u2726", NamedTextColor.AQUA, net.kyori.adventure.text.format.TextDecoration.BOLD));
            o.setDisplaySlot(DisplaySlot.SIDEBAR);
            o.numberFormat(NumberFormat.blank());
        }
        var bold = net.kyori.adventure.text.format.TextDecoration.BOLD;
        Element element = plugin.element(p);
        Weapon weapon = plugin.weapons.weapon(p);
        line(o, "element", 5, Component.text("Element: ", NamedTextColor.WHITE, bold)
                .append(Component.text(element == null ? "-" : element.title, element == null ? NamedTextColor.GRAY : element.color)));
        line(o, "weapon", 4, Component.text("Weapon: ", NamedTextColor.WHITE, bold)
                .append(Component.text(weapon == null ? "-" : weapon.title, NamedTextColor.GOLD)));
        line(o, "money", 3, Component.text("Money: ", NamedTextColor.WHITE, bold).append(Component.text("$" + balance(p), NamedTextColor.GREEN)));
        line(o, "points", 2, Component.text("Skill level: ", NamedTextColor.WHITE, bold)
                .append(Component.text(plugin.progress.points(p) + "/" + Progress.MAX_POINTS, NamedTextColor.AQUA)));
        line(o, "bounty", 1, Component.text("Bounty: ", NamedTextColor.WHITE, bold)
                .append(Component.text("$" + bounties.getLong(p.getUniqueId().toString()), NamedTextColor.RED)));

        // tab header and this player's own tab name
        p.sendPlayerListHeader(Component.text("Elemental SMP ", NamedTextColor.BLUE, bold)
                .append(Component.text("REVAMPED", NamedTextColor.WHITE, bold)));
        boolean holder = Arrays.stream(p.getInventory().getContents()).anyMatch(i -> plugin.mythics.elementOf(i) != null);
        Component name = Component.text((holder ? "\u2726 " : "") + p.getName(), element == null ? NamedTextColor.WHITE : element.color, bold);
        if (weapon != null) name = name.append(Component.text(" [" + weapon.title + "]", NamedTextColor.GOLD));
        p.playerListName(name);

        // name tags above heads: each viewer's board needs a team per player
        for (Player other : Bukkit.getOnlinePlayers()) {
            String id = "w" + other.getUniqueId().toString().substring(0, 15);
            Team team = board.getTeam(id);
            if (team == null) team = board.registerNewTeam(id);
            Weapon theirs = plugin.weapons.weapon(other);
            team.suffix(theirs == null ? Component.empty() : Component.text(" [" + theirs.title + "]", NamedTextColor.GOLD));
            if (!team.hasEntry(other.getName())) team.addEntry(other.getName());
        }
        if (p.getScoreboard() != board) p.setScoreboard(board);
    }

    private void line(Objective o, String id, int order, Component text) {
        Score s = o.getScore(id);
        s.setScore(order);
        s.customName(text);
    }

    private void save() {
        try { bounties.save(file); } catch (IOException e) { plugin.getLogger().warning("Could not save bounties: " + e.getMessage()); }
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
        switch (cmd.getName()) {
            case "balance" -> p.sendMessage("Balance: $" + balance(p));
            case "shop" -> {
                if (p.isOp()) open(p, "main");
                else p.sendMessage("Find a Shop Owner and right-click them.");
            }
            case "withdraw" -> {
                long n = args.length == 1 ? number(args[0]) : -1;
                if (n < 0) return false;
                if (n > plugin.progress.points(p)) { p.sendMessage("You only have " + plugin.progress.points(p) + " skill points."); return true; }
                plugin.progress.addPoints(p, (int) -n);
                give(p, plugin.progress.tome((int) n));
                p.sendMessage("Withdrew " + n + " skill points into a tome.");
            }
            case "pay" -> {
                if (args.length != 2) return false;
                Player to = Bukkit.getPlayerExact(args[0]);
                long n = number(args[1]);
                if (to == null || to.equals(p) || n < 0 || n > balance(p)) { p.sendMessage("Can't pay that."); return true; }
                add(p, -n);
                add(to, n);
                p.sendMessage("Paid $" + n + " to " + to.getName());
                to.sendMessage(p.getName() + " paid you $" + n);
            }
            case "bounty" -> {
                if (args.length == 1 && args[0].equalsIgnoreCase("list")) {
                    p.sendMessage("Bounties:");
                    for (String id : bounties.getKeys(false))
                        p.sendMessage(" " + Bukkit.getOfflinePlayer(UUID.fromString(id)).getName() + " - $" + bounties.getLong(id));
                    return true;
                }
                if (args.length != 2) return false;
                Player target = Bukkit.getPlayerExact(args[0]);
                long n = number(args[1]);
                if (target == null || target.equals(p) || n < 0 || n > balance(p)) { p.sendMessage("Can't place that bounty."); return true; }
                add(p, -n);
                String id = target.getUniqueId().toString();
                bounties.set(id, bounties.getLong(id) + n);
                save();
                Bukkit.broadcast(Component.text(p.getName() + " put a $" + n + " bounty on " + target.getName()
                        + " (total $" + bounties.getLong(id) + ")", NamedTextColor.RED));
            }
            case "eco" -> {
                if (!p.isOp() || args.length != 2) return false;
                Player to = Bukkit.getPlayerExact(args[0]);
                long n = number(args[1]);
                if (to == null || n < 0) return false;
                add(to, n);
                p.sendMessage("Gave $" + n + " to " + to.getName());
            }
            default -> { return false; }
        }
        return true;
    }

    @EventHandler public void kill(PlayerDeathEvent ev) {
        Player victim = ev.getEntity(), killer = victim.getKiller();
        String id = victim.getUniqueId().toString();
        long reward = bounties.getLong(id);
        if (reward <= 0 || killer == null || killer.equals(victim) || Powers.ally(killer, victim)) return;
        bounties.set(id, null);
        save();
        add(killer, reward);
        Bukkit.broadcast(Component.text(killer.getName() + " claimed the $" + reward + " bounty on " + victim.getName(), NamedTextColor.GOLD));
    }

    @EventHandler public void quit(PlayerQuitEvent ev) { boards.remove(ev.getPlayer().getUniqueId()); }

    void open(Player p, String page) {
        Shop shop = new Shop();
        shop.inv = Bukkit.createInventory(shop, 54, Component.text("Shop - " + page + " ($" + balance(p) + ")"));
        if (page.equals("main")) {
            link(shop, 20, Material.DIAMOND_CHESTPLATE, "armor");
            link(shop, 22, Material.DIAMOND_PICKAXE, "tools");
            link(shop, 24, Material.GOLDEN_APPLE, "food");
            link(shop, 30, Material.ENCHANTED_BOOK, "enchants");
            link(shop, 32, Material.COBWEB, "misc");
        } else {
            link(shop, 49, Material.ARROW, "main");
        }
        switch (page) {
            case "armor" -> {
                String[] tiers = {"LEATHER", "CHAINMAIL", "IRON", "DIAMOND"};
                String[] parts = {"HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS"};
                long[] base = {20, 50, 120, 500};
                long[] factor = {5, 8, 7, 4};
                for (int t = 0; t < 4; t++)
                    for (int i = 0; i < 4; i++)
                        offer(shop, t * 9 + i + 2, new ItemStack(Material.valueOf(tiers[t] + "_" + parts[i])), base[t] * factor[i] / 4);
            }
            case "tools" -> {
                String[] kinds = {"SWORD", "PICKAXE", "AXE", "SHOVEL", "HOE"};
                long[] prices = {600, 800, 700, 300, 250};
                for (int i = 0; i < 5; i++) offer(shop, 11 + i, new ItemStack(Material.valueOf("DIAMOND_" + kinds[i])), prices[i]);
                offer(shop, 21, new ItemStack(Material.BOW), 150);
                offer(shop, 22, new ItemStack(Material.CROSSBOW), 200);
                offer(shop, 23, new ItemStack(Material.ARROW, 32), 60);
                offer(shop, 30, plugin.scythes.scythe("IRON"), 300);
                offer(shop, 32, plugin.scythes.scythe("DIAMOND"), 900);
            }
            case "food" -> {
                offer(shop, 21, new ItemStack(Material.GOLDEN_APPLE), 100);
                offer(shop, 23, new ItemStack(Material.GOLDEN_CARROT, 16), 80);
            }
            case "enchants" -> {
                Object[][] books = {
                    {Enchantment.SHARPNESS, 4, 600}, {Enchantment.PROTECTION, 4, 700}, {Enchantment.EFFICIENCY, 4, 400},
                    {Enchantment.UNBREAKING, 3, 350}, {Enchantment.POWER, 4, 500}, {Enchantment.FORTUNE, 3, 800},
                    {Enchantment.FEATHER_FALLING, 4, 300}, {Enchantment.LOOTING, 3, 600}, {Enchantment.MENDING, 1, 1500},
                    {Enchantment.QUICK_CHARGE, 3, 400}};
                for (int i = 0; i < books.length; i++) {
                    ItemStack book = new ItemStack(Material.ENCHANTED_BOOK);
                    EnchantmentStorageMeta meta = (EnchantmentStorageMeta) book.getItemMeta();
                    meta.addStoredEnchant((Enchantment) books[i][0], (Integer) books[i][1], true);
                    book.setItemMeta(meta);
                    offer(shop, 9 + i + (i / 5) * 4 + 2, book, (Integer) books[i][2]);
                }
                offer(shop, 30, plugin.scythes.book("reaping"), 1200);
                offer(shop, 32, plugin.scythes.book("spewing"), 1500);
            }
            case "misc" -> {
                offer(shop, 20, new ItemStack(Material.COBWEB, 8), 120);
                offer(shop, 22, new ItemStack(Material.WATER_BUCKET), 60);
                offer(shop, 24, new ItemStack(Material.LAVA_BUCKET), 200);
            }
            default -> {}
        }
        p.openInventory(shop.inv);
    }

    private void link(Shop shop, int slot, Material icon, String page) {
        ItemStack item = new ItemStack(icon);
        var meta = item.getItemMeta();
        meta.displayName(Component.text(page.equals("main") ? "Back" : page.toUpperCase(Locale.ROOT), NamedTextColor.YELLOW));
        item.setItemMeta(meta);
        shop.inv.setItem(slot, item);
        shop.links.put(slot, page);
    }

    private void offer(Shop shop, int slot, ItemStack item, long price) {
        price = Math.max(1, price * 7 / 10); // 30% off
        ItemStack shown = item.clone();
        var meta = shown.getItemMeta();
        meta.lore(List.of(Component.text("Price: $" + price, NamedTextColor.GREEN)));
        shown.setItemMeta(meta);
        shop.inv.setItem(slot, shown);
        shop.offers.put(slot, new Offer(item, price));
    }

    @EventHandler public void click(InventoryClickEvent ev) {
        if (!(ev.getView().getTopInventory().getHolder() instanceof Shop shop)) return;
        ev.setCancelled(true);
        Player p = (Player) ev.getWhoClicked();
        String page = shop.links.get(ev.getRawSlot());
        if (page != null) { Bukkit.getScheduler().runTask(plugin, () -> open(p, page)); return; }
        Offer offer = shop.offers.get(ev.getRawSlot());
        if (offer == null) return;
        if (balance(p) < offer.price()) { p.sendMessage("Not enough money."); return; }
        add(p, -offer.price());
        give(p, offer.item().clone());
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);
    }

    @EventHandler public void drag(InventoryDragEvent ev) {
        if (ev.getView().getTopInventory().getHolder() instanceof Shop) ev.setCancelled(true);
    }
}

package me.brawl;

import java.util.*;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;

/** Spawn selection, reroll items, recipes, kills, skill tree and cooldown bars. */
public class Progress implements Listener {
    private record Node(int slot, String name, String info, int cost, int needs, Material icon) {}
    private static final Node[] NODES = {
        new Node(10, "Power 2", "Unlocks your second active.", 2, -1, Material.IRON_SWORD),
        new Node(12, "Ultimate", "Unlocks your third active.", 4, 0, Material.NETHER_STAR),
        new Node(14, "Swift I", "10% shorter cooldowns.", 2, -1, Material.SUGAR),
        new Node(23, "Swift II", "Another 10% shorter.", 3, 2, Material.CLOCK),
        new Node(16, "Might I", "+10% ability damage.", 2, -1, Material.BLAZE_POWDER),
        new Node(25, "Might II", "Another +10% damage.", 3, 4, Material.BLAZE_ROD)
    };
    private static class Tree implements InventoryHolder {
        Inventory inv;
        public Inventory getInventory() { return inv; }
    }
    private record Notice(Component text, long until) {}

    private final BrawlPlugin plugin;
    private final NamespacedKey points, kills, nodes, itemKey;
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private final Map<UUID, Notice> notices = new HashMap<>();
    private final Map<String, Long> recentKills = new HashMap<>();

    Progress(BrawlPlugin plugin) {
        this.plugin = plugin;
        points = new NamespacedKey(plugin, "points");
        kills = new NamespacedKey(plugin, "kills");
        nodes = new NamespacedKey(plugin, "nodes");
        itemKey = new NamespacedKey(plugin, "item");

        ShapedRecipe reroll = new ShapedRecipe(new NamespacedKey(plugin, "reroll"), custom("reroll"));
        reroll.shape("ADA", "DED", "ADA");
        reroll.setIngredient('A', Material.AMETHYST_SHARD);
        reroll.setIngredient('D', Material.DIAMOND);
        reroll.setIngredient('E', Material.ENDER_PEARL);
        Bukkit.addRecipe(reroll);

        ShapedRecipe tome = new ShapedRecipe(new NamespacedKey(plugin, "tome"), custom("tome"));
        tome.shape("GLG", "LBL", "GLG");
        tome.setIngredient('G', Material.GOLD_INGOT);
        tome.setIngredient('L', Material.LAPIS_LAZULI);
        tome.setIngredient('B', Material.BOOK);
        Bukkit.addRecipe(tome);
    }

    int points(Player p) { return get(p, points); }
    void maxOut(Player p) { set(p, nodes, (1 << NODES.length) - 1); }

    void toggleHud(Player p) {
        var key = new NamespacedKey(plugin, "text_hud");
        boolean on = p.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
        if (on) p.getPersistentDataContainer().remove(key);
        else p.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        p.sendMessage(on ? "Icon bars on (needs the texture pack)." : "Text bars on.");
    }

    private boolean artHud(Player p) {
        return !p.getPersistentDataContainer().has(new NamespacedKey(plugin, "text_hud"), PersistentDataType.BYTE);
    }

    /** Icon, ten slices of bar art filled as the cooldown recovers, then the seconds left. */
    private Component artBar(long number, long left, long total, boolean open) {
        int n = (int) number;
        int filled = !open ? 0 : (int) (10 * (1 - Math.min(1.0, (double) left / Math.max(1, total))));
        StringBuilder glyphs = new StringBuilder().append((char) (0xE200 + n));
        for (int i = 0; i < 10; i++) glyphs.append((char) (i < filled ? 0xE300 + n * 16 + i : 0xE800)).append('\uF801');
        String time = !open ? " locked" : left > 0 ? " " + (left / 1000 + 1) + "s" : "";
        return Component.text(glyphs.toString(), NamedTextColor.WHITE).font(net.kyori.adventure.key.Key.key("brawl", "hud"))
                .append(Component.text(time + "  ").font(net.kyori.adventure.key.Key.key("minecraft", "default")));
    }
    static final int MAX_POINTS = 20;
    void addPoints(Player p, int amount) { set(p, points, Math.min(MAX_POINTS, get(p, points) + amount)); }

    ItemStack tome(int amount) {
        ItemStack stack = custom("tome");
        var meta = stack.getItemMeta();
        meta.lore(List.of(Component.text("Right-click: +" + amount + " skill points", NamedTextColor.GRAY)));
        meta.getPersistentDataContainer().set(new NamespacedKey(plugin, "amount"), PersistentDataType.INTEGER, amount);
        stack.setItemMeta(meta);
        return stack;
    }

    ItemStack custom(String id) {
        boolean reroll = id.equals("reroll");
        ItemStack stack = new ItemStack(Material.PAPER);
        var meta = stack.getItemMeta();
        meta.displayName(Component.text(reroll ? "Reroll Core" : "Skill Tome", reroll ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.AQUA));
        meta.lore(List.of(Component.text(reroll ? "Right-click: get a random new element" : "Right-click: +1 skill point", NamedTextColor.GRAY)));
        meta.setItemModel(new NamespacedKey("brawl", id));
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, id);
        stack.setItemMeta(meta);
        return stack;
    }

    private int get(Player p, NamespacedKey k) { return p.getPersistentDataContainer().getOrDefault(k, PersistentDataType.INTEGER, 0); }
    private void set(Player p, NamespacedKey k, int v) { p.getPersistentDataContainer().set(k, PersistentDataType.INTEGER, v); }
    private boolean has(Player p, int node) { return (get(p, nodes) & (1 << node)) != 0; }

    boolean unlocked(Player p, int slot) { return slot == 0 || has(p, slot - 1); }
    double cooldownFactor(Player p) { return 1 - (has(p, 2) ? 0.1 : 0) - (has(p, 3) ? 0.1 : 0); }
    double damageFactor(Player p) { return 1 + (has(p, 4) ? 0.1 : 0) + (has(p, 5) ? 0.1 : 0); }

    void openTree(Player p) {
        Tree tree = new Tree();
        tree.inv = Bukkit.createInventory(tree, 36, Component.text("Skill Tree - " + get(p, points) + " points, " + get(p, kills) + " kills"));
        for (int i = 0; i < NODES.length; i++) {
            Node n = NODES[i];
            boolean owned = has(p, i);
            ItemStack stack = new ItemStack(n.icon());
            var meta = stack.getItemMeta();
            meta.displayName(Component.text(n.name(), owned ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
            String state = owned ? "Unlocked" : "Cost: " + n.cost() + " points" + (n.needs() < 0 ? "" : ", needs " + NODES[n.needs()].name());
            meta.lore(List.of(Component.text(n.info(), NamedTextColor.GRAY), Component.text(state, NamedTextColor.WHITE)));
            meta.setEnchantmentGlintOverride(owned);
            stack.setItemMeta(meta);
            tree.inv.setItem(n.slot(), stack);
        }
        p.openInventory(tree.inv);
    }

    @EventHandler public void treeClick(InventoryClickEvent ev) {
        if (!(ev.getView().getTopInventory().getHolder() instanceof Tree)) return;
        ev.setCancelled(true);
        Player p = (Player) ev.getWhoClicked();
        for (int i = 0; i < NODES.length; i++) {
            Node n = NODES[i];
            if (n.slot() != ev.getRawSlot() || has(p, i)) continue;
            if ((n.needs() >= 0 && !has(p, n.needs())) || get(p, points) < n.cost()) {
                p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
                return;
            }
            set(p, points, get(p, points) - n.cost());
            set(p, nodes, get(p, nodes) | (1 << i));
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
            Bukkit.getScheduler().runTask(plugin, () -> openTree(p));
        }
    }

    @EventHandler public void treeDrag(InventoryDragEvent ev) {
        if (ev.getView().getTopInventory().getHolder() instanceof Tree) ev.setCancelled(true);
    }

    private void forceChoice(Player p, long delay) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && !p.isDead() && plugin.element(p) == null
                    && !(p.getOpenInventory().getTopInventory().getHolder() instanceof Menu)) Menu.open(p, Element.EMBER);
        }, delay);
    }

    @EventHandler public void join(PlayerJoinEvent ev) { forceChoice(ev.getPlayer(), 40L); }
    @EventHandler public void respawn(PlayerRespawnEvent ev) { forceChoice(ev.getPlayer(), 20L); }
    @EventHandler public void close(InventoryCloseEvent ev) {
        if (ev.getInventory().getHolder() instanceof Menu && ev.getReason() != InventoryCloseEvent.Reason.DISCONNECT
                && ev.getPlayer() instanceof Player p) forceChoice(p, 10L);
    }

    @EventHandler public void useItem(PlayerInteractEvent ev) {
        if (ev.getAction() != Action.RIGHT_CLICK_AIR && ev.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        ItemStack stack = ev.getItem();
        if (stack == null || !stack.hasItemMeta()) return;
        String id = stack.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        if (id == null) return;
        ev.setCancelled(true);
        Player p = ev.getPlayer();
        if (id.equals("tome")) {
            int amount = stack.getItemMeta().getPersistentDataContainer()
                    .getOrDefault(new NamespacedKey(plugin, "amount"), PersistentDataType.INTEGER, 1);
            if (points(p) + amount > MAX_POINTS) { p.sendMessage("That would pass the " + MAX_POINTS + " point cap."); return; }
            addPoints(p, amount);
            p.sendMessage("+" + amount + " skill points. Spend them in /brawl skills");
        } else {
            Element old = plugin.element(p);
            if (old == null || plugin.powers.busy(p)) return;
            List<Element> choices = new ArrayList<>(List.of(Element.values()));
            choices.remove(old);
            Element next = choices.get(new Random().nextInt(choices.size()));
            plugin.choose(p, next);
            plugin.powers.fx(p, next, true);
            p.showTitle(net.kyori.adventure.title.Title.title(Component.text(next.title, next.color), Component.text("Your new element")));
        }
        stack.setAmount(stack.getAmount() - 1);
        p.playSound(p.getLocation(), Sound.ITEM_TOTEM_USE, 0.5f, 1.4f);
    }

    /** +1 point per player kill, a Reroll Core every 3rd. Same victim counts once per 10 minutes. */
    @EventHandler public void kill(PlayerDeathEvent ev) {
        Player victim = ev.getEntity(), killer = victim.getKiller();
        if (killer == null || killer.equals(victim)) return;
        String pair = killer.getUniqueId() + ":" + victim.getUniqueId();
        long now = System.currentTimeMillis();
        if (now - recentKills.getOrDefault(pair, 0L) < 600_000L) return;
        recentKills.put(pair, now);
        addPoints(killer, 1);
        set(killer, kills, get(killer, kills) + 1);
        killer.sendMessage("Kill counted: +1 skill point.");
        if (get(killer, kills) % 3 == 0) {
            killer.getInventory().addItem(custom("reroll")).values()
                    .forEach(left -> killer.getWorld().dropItemNaturally(killer.getLocation(), left));
            killer.sendMessage("You earned a Reroll Core!");
        }
    }

    @EventHandler public void quit(PlayerQuitEvent ev) { hide(ev.getPlayer()); }

    void hide(Player p) {
        BossBar bar = bars.remove(p.getUniqueId());
        if (bar != null) p.hideBossBar(bar);
        notices.remove(p.getUniqueId());
    }

    void notice(Player p, Component text) { notices.put(p.getUniqueId(), new Notice(text, System.currentTimeMillis() + 1500)); }

    /** Powers 1 and 2 above the hotbar, ultimate on the boss bar. */
    void hud() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Element e = plugin.element(p);
            if (e == null) { hide(p); continue; }
            p.getWorld().spawnParticle(e.particle, p.getLocation().add(0, 0.2, 0), 2, 0.3, 0.1, 0.3, 0.01);
            long[] cd = plugin.ready.getOrDefault(p.getUniqueId(), new long[Element.values().length * 3]);
            float[] fill = new float[3];
            long[] left = new long[3];
            for (int s = 0; s < 3; s++) {
                int index = e.ordinal() * 3 + s;
                left[s] = Math.max(0, cd[index] - now);
                long total = plugin.duration.getOrDefault(p.getUniqueId() + ":" + index, 1L);
                fill[s] = Math.max(0f, Math.min(1f, 1f - (float) left[s] / total));
            }
            Component line = Component.empty();
            for (int s = 0; s < 2; s++) {
                if (artHud(p)) {
                    long total = plugin.duration.getOrDefault(p.getUniqueId() + ":" + (e.ordinal() * 3 + s), 1L);
                    line = line.append(artBar(e.ordinal() * 4 + s, left[s], total, unlocked(p, s)));
                    continue;
                }
                String state = !unlocked(p, s) ? "LOCKED" : "|".repeat((int) (fill[s] * 15)) + (left[s] > 0 ? " " + (left[s] / 1000 + 1) + "s" : " READY");
                line = line.append(Component.text((s + 1) + " " + e.actives[s].split("\\|")[0] + " " + state + "   ",
                        left[s] == 0 && unlocked(p, s) ? e.color : NamedTextColor.GRAY));
            }
            if (e == Element.ARCANE) line = line.append(Component.text("Elixir " + plugin.elixir.getOrDefault(p.getUniqueId(), 60), e.color));
            long[] weapon = plugin.relics.heldBar(p);
            if (artHud(p) && weapon != null) line = line.append(artBar(weapon[0], weapon[1], weapon[2], true));
            Notice n = notices.get(p.getUniqueId());
            p.sendActionBar(n != null && n.until() > now ? n.text() : line);

            BossBar bar = bars.computeIfAbsent(p.getUniqueId(), k -> {
                BossBar b = BossBar.bossBar(Component.empty(), 0f, BossBar.Color.PURPLE, BossBar.Overlay.NOTCHED_10);
                p.showBossBar(b);
                return b;
            });
            String state = !unlocked(p, 2) ? "LOCKED" : left[2] > 0 ? (left[2] / 1000 + 1) + "s" : "READY";
            bar.name(Component.text(e.title + " Ultimate: " + e.actives[2].split("\\|")[0] + " - " + state + plugin.mythics.status(p, e), e.color));
            bar.progress(unlocked(p, 2) ? fill[2] : 0f);
            if (artHud(p)) {
                Component top = artBar(e.ordinal() * 4 + 2, left[2], plugin.duration.getOrDefault(p.getUniqueId() + ":" + (e.ordinal() * 3 + 2), 1L), unlocked(p, 2));
                long aghanim = plugin.mythics.barLeft(p, e);
                if (aghanim >= 0) top = top.append(artBar(e.ordinal() * 4 + 3, aghanim, plugin.mythics.barTotal(e), true));
                bar.name(top);
            }
        }
    }
}

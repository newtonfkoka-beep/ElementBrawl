package me.brawl;

import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.*;
import org.bukkit.scheduler.BukkitRunnable;

/** /randomize aghanim, the scepter choice menu, and the no-storage rule. */
public class AghanimEvent implements Listener, CommandExecutor {
    private static class Choice implements InventoryHolder {
        final String shrine;
        Inventory inv;
        Choice(String shrine) { this.shrine = shrine; }
        public Inventory getInventory() { return inv; }
    }

    private final BrawlPlugin plugin;
    private boolean running;

    AghanimEvent(BrawlPlugin plugin) { this.plugin = plugin; }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!sender.isOp() || args.length != 1 || !args[0].equalsIgnoreCase("aghanim")) return false;
        World world = Bukkit.getWorlds().stream().filter(w -> w.getEnvironment() == World.Environment.NORMAL).findFirst().orElse(null);
        if (plugin.book.allClaimed()) { sender.sendMessage("All ten Aghanims already exist."); return true; }
        if (world == null || running) { sender.sendMessage("An event is already starting, or there is no overworld."); return true; }
        running = true;
        BossBar bar = BossBar.bossBar(Component.text("Choosing where the Aghanim lands...", NamedTextColor.AQUA), 0f,
                BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
        Bukkit.getOnlinePlayers().forEach(p -> p.showBossBar(bar));
        new BukkitRunnable() {
            int i = 0;
            @Override public void run() {
                if (i < 10) { bar.progress(++i / 10f); return; }
                cancel();
                Bukkit.getOnlinePlayers().forEach(p -> p.hideBossBar(bar));
                drop(world);
            }
        }.runTaskTimer(plugin, 0L, 20L);
        return true;
    }

    private void drop(World world) {
        WorldBorder border = world.getWorldBorder();
        // inside the world border, capped at 5000 blocks from its centre
        int radius = (int) Math.max(1, Math.min(5000, border.getSize() / 2 - 16));
        int x = border.getCenter().getBlockX() + ThreadLocalRandom.current().nextInt(-radius, radius + 1);
        int z = border.getCenter().getBlockZ() + ThreadLocalRandom.current().nextInt(-radius, radius + 1);
        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk -> {
            running = false;
            Location at = new Location(world, x, world.getHighestBlockYAt(x, z) + 1, z);
            plugin.shrines.createScepter(at);
            Bukkit.broadcast(Component.text("An Aghanim's Scepter has landed at " + x + " " + at.getBlockY() + " " + z, NamedTextColor.AQUA));
            Bukkit.getOnlinePlayers().forEach(p -> p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 1f));
        });
    }

    void openChoice(Player p, String shrine) {
        Choice choice = new Choice(shrine);
        choice.inv = Bukkit.createInventory(choice, 18, Component.text("Choose your Aghanim"));
        for (Element e : Element.values()) {
            ItemStack shown = plugin.mythics.item(e);
            if (plugin.book.claimed(e)) {
                shown = new ItemStack(Material.BARRIER);
                var meta = shown.getItemMeta();
                meta.displayName(Text.plain(e.title + " is already taken", NamedTextColor.RED));
                shown.setItemMeta(meta);
            }
            choice.inv.setItem(e.ordinal(), shown);
        }
        p.openInventory(choice.inv);
    }

    @EventHandler public void choose(InventoryClickEvent ev) {
        if (!(ev.getView().getTopInventory().getHolder() instanceof Choice choice)) return;
        ev.setCancelled(true);
        int slot = ev.getRawSlot();
        if (slot < 0 || slot >= Element.values().length) return;
        Player p = (Player) ev.getWhoClicked();
        Element e = Element.values()[slot];
        Bukkit.getScheduler().runTask(plugin, () -> {
            p.closeInventory();
            if (plugin.book.claimed(e)) { p.sendMessage("That element is already taken. Pick another."); return; }
            if (!plugin.shrines.take(choice.shrine)) { p.sendMessage("Someone else already took it."); return; }
            plugin.book.claim(e);
            plugin.choose(p, e);
            plugin.progress.maxOut(p);
            plugin.shrines.force(p, plugin.mythics.item(e));
            plugin.powers.fx(p, e, true);
            Bukkit.broadcast(Component.text(p.getName() + " claimed the " + e.title + " Aghanim!", e.color));
        });
    }

    @EventHandler public void dragChoice(InventoryDragEvent ev) {
        if (ev.getView().getTopInventory().getHolder() instanceof Choice) ev.setCancelled(true);
    }

    // ---- a scepter can never be stored or dropped ----

    private boolean scepter(ItemStack s) { return plugin.mythics.elementOf(s) != null; }

    @EventHandler(priority = EventPriority.HIGH) public void click(InventoryClickEvent ev) {
        Player p = (Player) ev.getWhoClicked();
        ItemStack current = ev.getCurrentItem(), cursor = ev.getCursor();
        ItemStack swapped = ev.getHotbarButton() >= 0 ? p.getInventory().getItem(ev.getHotbarButton()) : null;
        if (ev.getClick() == ClickType.SWAP_OFFHAND) swapped = p.getInventory().getItemInOffHand();
        if (!scepter(current) && !scepter(cursor) && !scepter(swapped)) return;
        boolean container = ev.getView().getTopInventory().getType() != InventoryType.CRAFTING;
        boolean bundle = (current != null && current.getType().name().endsWith("BUNDLE"))
                || (cursor != null && cursor.getType().name().endsWith("BUNDLE"));
        if (container || bundle || ev.getSlotType() == InventoryType.SlotType.CRAFTING
                || ev.getSlotType() == InventoryType.SlotType.OUTSIDE) ev.setCancelled(true);
    }

    @EventHandler public void drag(InventoryDragEvent ev) {
        if (!scepter(ev.getOldCursor())) return;
        int top = ev.getView().getTopInventory().getSize();
        if (ev.getView().getTopInventory().getType() != InventoryType.CRAFTING || ev.getRawSlots().stream().anyMatch(s -> s < top))
            ev.setCancelled(true);
    }

    @EventHandler public void dropItem(PlayerDropItemEvent ev) {
        if (scepter(ev.getItemDrop().getItemStack())) ev.setCancelled(true);
    }

    @EventHandler public void frame(PlayerInteractEntityEvent ev) {
        if (scepter(ev.getPlayer().getInventory().getItem(ev.getHand()))) ev.setCancelled(true);
    }

    @EventHandler public void stand(PlayerArmorStandManipulateEvent ev) {
        if (scepter(ev.getPlayerItem())) ev.setCancelled(true);
    }

    @EventHandler public void mobPickup(EntityPickupItemEvent ev) {
        if (!(ev.getEntity() instanceof Player) && scepter(ev.getItem().getItemStack())) ev.setCancelled(true);
    }
}

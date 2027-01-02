package me.brawl;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

public class BrawlPlugin extends JavaPlugin {
    private NamespacedKey key;
    final Map<UUID, long[]> ready = new HashMap<>();
    final Map<UUID, Integer> elixir = new HashMap<>();
    Powers powers;
    Progress progress;
    Economy economy;
    Creeps creeps;
    Mythics mythics;
    Shrines shrines;
    Epics epics;
    Curses curses;
    Relics relics;
    AghanimEvent event;
    Book book;
    Extras extras;
    Traits traits;
    Weapons weapons;
    Settings settings;
    Scythes scythes;
    Gui gui;
    Arsenal arsenal;
    final Map<String, Long> duration = new HashMap<>();

    @Override public void onEnable() {
        key = new NamespacedKey(this, "element");
        settings = new Settings(this);
        weapons = new Weapons(this);
        powers = new Powers(this);
        progress = new Progress(this);
        getServer().getPluginManager().registerEvents(progress, this);
        getServer().getScheduler().runTaskTimer(this, progress::hud, 20L, 4L);
        economy = new Economy(this);
        creeps = new Creeps(this);
        mythics = new Mythics(this);
        shrines = new Shrines(this);
        epics = new Epics(this);
        curses = new Curses(this);
        relics = new Relics(this);
        event = new AghanimEvent(this);
        getServer().getPluginManager().registerEvents(relics, this);
        getServer().getPluginManager().registerEvents(event, this);
        getCommand("relic").setExecutor(relics);
        getCommand("randomize").setExecutor(event);
        for (var listener : List.of(shrines, epics, curses)) getServer().getPluginManager().registerEvents(listener, this);
        extras = new Extras(this);
        getServer().getPluginManager().registerEvents(extras, this);
        getCommand("shopowner").setExecutor(extras);
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(extras::tick), 20L, 10L);
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(epics::madnessTick), 20L, 5L);
        traits = new Traits(this);
        getServer().getPluginManager().registerEvents(traits, this);
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(traits::tick), 20L, 10L);
        getServer().getPluginManager().registerEvents(settings, this);
        getServer().getPluginManager().registerEvents(weapons, this);
        getCommand("attack").setExecutor(weapons);
        getCommand("weapon").setExecutor(weapons);
        getCommand("brawlconfig").setExecutor(settings);
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(weapons::tick), 20L, 5L);
        scythes = new Scythes(this);
        getServer().getPluginManager().registerEvents(scythes, this);
        getCommand("scythe").setExecutor(scythes);
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(mythics::silenceTick), 20L, 5L);
        gui = new Gui(this);
        arsenal = new Arsenal(this);
        getServer().getPluginManager().registerEvents(arsenal, this);
        getCommand("menu").setExecutor(gui);
        book = new Book(this);
        getServer().getPluginManager().registerEvents(book, this);
        for (String name : List.of("item", "epic")) getCommand(name).setExecutor(epics);
        for (String name : List.of("mythics", "recipe", "skillpoints", "skilltree")) getCommand(name).setExecutor(book);
        getCommand("spawncreeps").setExecutor(creeps);
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(p -> {
            shrines.tick(p);
            curses.tick(p);
            epics.capApples(p);
        }), 20L, 20L);
        getServer().getPluginManager().registerEvents(mythics, this);
        getCommand("aghanim").setExecutor(mythics);
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(mythics::armorTick), 20L, 20L);
        getServer().getPluginManager().registerEvents(economy, this);
        getServer().getPluginManager().registerEvents(creeps, this);
        for (String name : List.of("shop", "balance", "pay", "bounty", "withdraw", "eco")) getCommand(name).setExecutor(economy);
        getCommand("creep").setExecutor(creeps);
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(economy::sidebar), 20L, 20L);
        getServer().getScheduler().runTaskTimer(this, creeps::spawnWave, 100L, 200L);
        getServer().getPluginManager().registerEvents(new Listeners(this), this);
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(powers::tick), 20L, 20L);
    }

    @Override public void onDisable() { mythics.shutdown(); shrines.shutdown(); relics.shutdown(); extras.shutdown(); weapons.shutdown(); arsenal.shutdown(); getServer().getOnlinePlayers().forEach(p -> { powers.cleanup(p); progress.hide(p); }); }

    Element element(Player p) {
        String s = p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        try { return s == null ? null : Element.valueOf(s); } catch (IllegalArgumentException ex) { return null; }
    }

    /** Cooldowns are kept on purpose, so re-selecting cannot reset them. */
    void choose(Player p, Element e) {
        powers.cleanup(p);
        traits.purge(p); // nothing from the old element may linger
        if (e == null) p.getPersistentDataContainer().remove(key);
        else p.getPersistentDataContainer().set(key, PersistentDataType.STRING, e.name());
    }

    void use(Player p, int slot) {
        if (mythics.blocked(p)) { msg(p, "You can't use abilities right now", NamedTextColor.RED); return; }
        Element e = element(p);
        if (e == null) { msg(p, "Pick an element first: /brawl select", NamedTextColor.RED); return; }
        if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || powers.busy(p)) return;
        if (!progress.unlocked(p, slot)) { return; }
        long now = System.currentTimeMillis();
        long[] cd = ready.computeIfAbsent(p.getUniqueId(), k -> new long[Element.values().length * 3]);
        int index = e.ordinal() * 3 + slot;
        boolean charged = e == Element.VOLT && slot == 0;
        if (cd[index] - now > (charged ? e.cooldowns[0] * 1000L : 0)) { return; }
        int cost = e == Element.ARCANE ? new int[]{12, 0, 40}[slot] : 0;
        int have = elixir.getOrDefault(p.getUniqueId(), 60);
        if (have < cost) { return; }
        if (!powers.cast(p, e, slot)) { msg(p, "No target", NamedTextColor.GRAY); return; }
        if (cost > 0) elixir.put(p.getUniqueId(), have - cost);
        long length = e.cooldowns[slot] * 10L * settings.get("e." + e.name() + ".cooldown");
        cd[index] = charged ? Math.max(cd[index], now) + length : now + length;
        duration.put(p.getUniqueId() + ":" + index, length);
        powers.fx(p, e, slot == 2);
        msg(p, e.actives[slot].split("\\|")[0] + "!", e.color);
    }

    void msg(Player p, String text, NamedTextColor color) {
        progress.notice(p, Component.text(text, color));
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
        if (cmd.getName().equals("power")) {
            if (args.length != 1 || !args[0].matches("[12345]")) return false;
            if (args[0].equals("4") || args[0].equals("5")) mythics.cast(p);
            else use(p, Integer.parseInt(args[0]) - 1);
            return true;
        }
        Element e = element(p);
        switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
            case "select" -> {
                if (e == null || p.isOp()) Menu.open(p, e == null ? Element.EMBER : e);
                else p.sendMessage("You already have an element. Use a Reroll Core to change it.");
            }
            case "skills" -> progress.openTree(p);
            case "hud" -> progress.toggleHud(p);
            case "menu" -> gui.main(p);
            case "pick" -> { if (args.length >= 2) weapons.choose(p, args[1], args.length > 2); }
            case "weapon" -> weapons.openChoice(p);
            case "second" -> {
                if (!p.getInventory().contains(org.bukkit.Material.DRAGON_EGG)) p.sendMessage("You need the Dragon Egg.");
                else weapons.openChoice(p, true);
            }
            case "give" -> {
                if (!p.isOp() || args.length != 2 || !args[1].matches("reroll|tome")) return false;
                p.getInventory().addItem(progress.custom(args[1]));
            }
            case "reset" -> { if (!p.isOp()) return false; choose(p, null); Menu.open(p, Element.EMBER); }
            case "info" -> {
                if (e == null) { p.sendMessage("No element yet. Use /brawl select"); break; }
                p.sendMessage(Component.text("== " + e.title + " ==", e.color));
                for (String s : e.passives) p.sendMessage("Passive - " + s.replace("|", ": "));
                for (int i = 0; i < 3; i++) p.sendMessage("/power " + (i + 1) + " - " + e.actives[i].replace("|", ": ") + " (" + e.cooldowns[i] + "s)");
            }
            default -> { return false; }
        }
        return true;
    }
}

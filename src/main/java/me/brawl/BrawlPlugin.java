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

    @Override public void onEnable() {
        key = new NamespacedKey(this, "element");
        powers = new Powers(this);
        getServer().getPluginManager().registerEvents(new Listeners(this), this);
        getServer().getScheduler().runTaskTimer(this, () -> getServer().getOnlinePlayers().forEach(powers::tick), 20L, 20L);
    }

    @Override public void onDisable() { getServer().getOnlinePlayers().forEach(powers::cleanup); }

    Element element(Player p) {
        String s = p.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        try { return s == null ? null : Element.valueOf(s); } catch (IllegalArgumentException ex) { return null; }
    }

    /** Cooldowns are kept on purpose, so re-selecting cannot reset them. */
    void choose(Player p, Element e) {
        powers.cleanup(p);
        if (e == null) p.getPersistentDataContainer().remove(key);
        else p.getPersistentDataContainer().set(key, PersistentDataType.STRING, e.name());
    }

    void use(Player p, int slot) {
        Element e = element(p);
        if (e == null) { msg(p, "Pick an element first: /brawl select", NamedTextColor.RED); return; }
        if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || powers.busy(p)) return;
        long now = System.currentTimeMillis();
        long[] cd = ready.computeIfAbsent(p.getUniqueId(), k -> new long[Element.values().length * 3]);
        int index = e.ordinal() * 3 + slot;
        if (cd[index] > now) { msg(p, "Ready in " + ((cd[index] - now) / 1000 + 1) + "s", NamedTextColor.RED); return; }
        int cost = e == Element.ARCANE ? new int[]{12, 6, 40}[slot] : 0;
        int have = elixir.getOrDefault(p.getUniqueId(), 60);
        if (have < cost) { msg(p, "Not enough Elixir (" + have + "/" + cost + ")", NamedTextColor.RED); return; }
        if (!powers.cast(p, e, slot)) { msg(p, "No target", NamedTextColor.GRAY); return; }
        if (cost > 0) elixir.put(p.getUniqueId(), have - cost);
        cd[index] = now + e.cooldowns[slot] * 1000L;
        msg(p, e.actives[slot].split("\\|")[0] + "!", e.color);
    }

    static void msg(Player p, String text, NamedTextColor color) { p.sendActionBar(Component.text(text, color)); }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
        if (cmd.getName().equals("power")) {
            if (args.length != 1 || !args[0].matches("[123]")) return false;
            use(p, Integer.parseInt(args[0]) - 1);
            return true;
        }
        Element e = element(p);
        switch (args.length == 0 ? "" : args[0].toLowerCase(Locale.ROOT)) {
            case "select" -> Menu.open(p, e == null ? Element.EMBER : e);
            case "reset" -> { choose(p, null); p.sendMessage("Element removed."); }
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

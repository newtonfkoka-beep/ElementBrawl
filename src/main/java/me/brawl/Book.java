package me.brawl;

import java.io.File;
import java.io.IOException;
import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.*;

/** /mythics, /recipe, /skillpoints, /skilltree and the record of claimed Aghanims. */
public class Book implements Listener, CommandExecutor {
    /** id, shape, then letter=MATERIAL pairs. Must match the registered recipes. */
    private static final String[][] RECIPES = {
        {"reroll", "ADA/DED/ADA", "A=AMETHYST_SHARD", "D=DIAMOND", "E=ENDER_PEARL"},
        {"tome", "GLG/LBL/GLG", "G=GOLD_BLOCK", "L=DIAMOND", "B=BOOK"},
        {"refresher", "ADA/DND/ADA", "A=AMETHYST_BLOCK", "D=DIAMOND", "N=NETHER_STAR"},
        {"lotus", "EPE/PGP/EPE", "E=EMERALD", "P=PINK_PETALS", "G=GOLDEN_APPLE"},
        {"madness", "BRB/RHR/BRB", "B=BLAZE_POWDER", "R=REDSTONE_BLOCK", "H=IRON_HELMET"},
        {"blink", "EDE/DSD/EDE", "E=ENDER_PEARL", "D=DIAMOND", "S=IRON_SWORD"},
        {"piercing", "DGD/GCG/DGD", "D=DIAMOND", "G=GLOWSTONE", "C=CROSSBOW"},
        {"waterbook", "PPP/PBP/PPP", "P=PRISMARINE_CRYSTALS", "B=BOOK"},
        {"god_apple", "GDG/DAD/GDG", "G=GOLD_BLOCK", "D=DIAMOND_BLOCK", "A=GOLDEN_APPLE"},
        {"stormbreaker", "NLN/NAN/ S ", "N=NETHERITE_INGOT", "L=LIGHTNING_ROD", "A=NETHERITE_AXE", "S=NETHER_STAR"},
        {"hammer", "BBB/BMB/ N ", "B=NETHERITE_BLOCK", "M=MACE", "N=NETHER_STAR"},
        {"scythe_wooden", "MMM/  S/ S ", "M=OAK_PLANKS", "S=STICK"},
        {"scythe_stone", "MMM/  S/ S ", "M=COBBLESTONE", "S=STICK"},
        {"scythe_copper", "MMM/  S/ S ", "M=COPPER_INGOT", "S=STICK"},
        {"scythe_iron", "MMM/  S/ S ", "M=IRON_INGOT", "S=STICK"},
        {"scythe_golden", "MMM/  S/ S ", "M=GOLD_INGOT", "S=STICK"},
        {"scythe_diamond", "MMM/  S/ S ", "M=DIAMOND", "S=STICK"},
        {"scythe_netherite", "MMM/  S/ S ", "M=NETHERITE_INGOT", "S=STICK"},
        {"reaping", "EFE/EBE/EEE", "E=ENDER_PEARL", "F=FISHING_ROD", "B=BOOK"},
        {"spewing", "RGR/RBR/RRR", "R=REDSTONE_BLOCK", "G=GHAST_TEAR", "B=BOOK"},
        {"dragonbane", " B / E / S ", "B=DRAGON_BREATH", "E=DRAGON_EGG", "S=NETHERITE_SWORD"}
    };

    private static class Page implements InventoryHolder {
        final boolean recipeList, mythics;
        Inventory inv;
        final Map<Integer, String> recipes = new HashMap<>();
        Page(boolean recipeList, boolean mythics) { this.recipeList = recipeList; this.mythics = mythics; }
        public Inventory getInventory() { return inv; }
    }

    private final BrawlPlugin plugin;
    private final File file;
    private final YamlConfiguration data;

    Book(BrawlPlugin plugin) {
        this.plugin = plugin;
        file = new File(plugin.getDataFolder(), "claimed.yml");
        data = YamlConfiguration.loadConfiguration(file);
    }

    boolean claimed(Element e) { return data.getStringList("claimed").contains(e.name()); }

    boolean allClaimed() { return Arrays.stream(Element.values()).allMatch(this::claimed); }

    /** Returns false if that Aghanim already exists. */
    boolean claim(Element e) {
        if (claimed(e)) return false;
        List<String> list = new ArrayList<>(data.getStringList("claimed"));
        list.add(e.name());
        data.set("claimed", list);
        save();
        return true;
    }

    void resetClaims() {
        data.set("claimed", null);
        save();
    }

    private void save() {
        try { data.save(file); } catch (IOException e) { plugin.getLogger().warning("Could not save claims: " + e.getMessage()); }
    }

    private ItemStack result(String id) {
        return Bukkit.getRecipe(new NamespacedKey(plugin, id)) instanceof ShapedRecipe r ? r.getResult() : new ItemStack(Material.BARRIER);
    }

    private void recipeList(Player p) {
        Page page = new Page(true, false);
        page.inv = Bukkit.createInventory(page, 27, Component.text("Recipes - click an item"));
        for (int i = 0; i < RECIPES.length; i++) {
            page.inv.setItem(i, result(RECIPES[i][0]));
            page.recipes.put(i, RECIPES[i][0]);
        }
        p.openInventory(page.inv);
    }

    private void recipe(Player p, String id) {
        for (String[] r : RECIPES) {
            if (!r[0].equals(id)) continue;
            Page page = new Page(false, false);
            page.inv = Bukkit.createInventory(page, 45, Component.text("Crafting recipe"));
            Map<Character, Material> keys = new HashMap<>();
            for (int i = 2; i < r.length; i++) keys.put(r[i].charAt(0), Material.valueOf(r[i].substring(2)));
            String[] rows = r[1].split("/");
            for (int y = 0; y < 3; y++)
                for (int x = 0; x < 3; x++) {
                    Material m = keys.get(rows[y].charAt(x));
                    if (m != null) page.inv.setItem(10 + y * 9 + x, new ItemStack(m));
                }
            page.inv.setItem(23, result(id));
            ItemStack back = new ItemStack(Material.ARROW);
            var meta = back.getItemMeta();
            meta.displayName(Text.plain("All recipes", NamedTextColor.YELLOW));
            back.setItemMeta(meta);
            page.inv.setItem(40, back);
            p.openInventory(page.inv);
        }
    }

    private void mythics(Player p) {
        Page page = new Page(false, true);
        page.inv = Bukkit.createInventory(page, 45, Component.text(p.isOp() ? "Click to take an item" : "Click to see the recipe"));
        for (Element e : Element.values()) page.inv.setItem(e.ordinal(), plugin.mythics.item(e));
        for (int i = 0; i < 6; i++) page.inv.setItem(18 + i, plugin.epics.item(i));
        String[] epicIds = {"refresher", "lotus", "madness", "blink", "piercing", "waterbook"};
        for (int i = 0; i < 6; i++) page.recipes.put(18 + i, epicIds[i]);
        String[] relicIds = {"stormbreaker", "hammer", "dragonbane"};
        for (int i = 0; i < 3; i++) {
            page.inv.setItem(27 + i, plugin.relics.item(i));
            page.recipes.put(27 + i, relicIds[i]);
        }
        String[] tiers = {"WOODEN", "STONE", "COPPER", "IRON", "GOLDEN", "DIAMOND", "NETHERITE"};
        for (int i = 0; i < tiers.length; i++) {
            page.inv.setItem(36 + i, plugin.scythes.scythe(tiers[i]));
            page.recipes.put(36 + i, "scythe_" + tiers[i].toLowerCase(Locale.ROOT));
        }
        page.inv.setItem(43, plugin.scythes.book("reaping"));
        page.recipes.put(43, "reaping");
        page.inv.setItem(44, plugin.scythes.book("spewing"));
        page.recipes.put(44, "spewing");
        p.openInventory(page.inv);
    }

    @EventHandler public void click(InventoryClickEvent ev) {
        if (!(ev.getView().getTopInventory().getHolder() instanceof Page page)) return;
        ev.setCancelled(true);
        Player p = (Player) ev.getWhoClicked();
        int slot = ev.getRawSlot();
        if (slot < 0 || slot >= page.inv.getSize()) return;
        ItemStack clicked = page.inv.getItem(slot);
        if (clicked == null) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (page.mythics && p.isOp()) {
                if (slot < Element.values().length && !claim(Element.values()[slot])) {
                    p.sendMessage("That Aghanim already exists. Use /aghanim reset to clear the records.");
                    return;
                }
                Economy.give(p, clicked.clone());
            } else if (page.recipes.containsKey(slot)) recipe(p, page.recipes.get(slot));
            else if (page.mythics) p.sendMessage("Aghanims can't be crafted. They come from the scepter event.");
            else if (!page.recipeList && slot == 40) recipeList(p);
        });
    }

    @EventHandler public void drag(InventoryDragEvent ev) {
        if (ev.getView().getTopInventory().getHolder() instanceof Page) ev.setCancelled(true);
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("Players only."); return true; }
        switch (cmd.getName()) {
            case "mythics" -> mythics(p);
            case "recipe" -> recipeList(p);
            case "skilltree" -> plugin.progress.openTree(p);
            case "skillpoints" -> p.sendMessage("Skill points: " + plugin.progress.points(p) + "/" + Progress.MAX_POINTS + ". Spend them in /skilltree");
            default -> { return false; }
        }
        return true;
    }
}

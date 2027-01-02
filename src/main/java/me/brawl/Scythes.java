package me.brawl;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.command.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

/** The Scythe (wood to netherite) and its two enchantments, Reaping and Spewing. */
public class Scythes implements Listener, CommandExecutor {
    enum Tier {
        WOODEN("Wooden", 5), STONE("Stone", 6), COPPER("Copper", 6), IRON("Iron", 7), GOLDEN("Golden", 5), DIAMOND("Diamond", 8), NETHERITE("Netherite", 9);
        final String title; final double damage;
        Tier(String title, double damage) { this.title = title; this.damage = damage; }
    }

    private final BrawlPlugin plugin;
    private final NamespacedKey scythe, book, reaping, spewing;
    private final Map<UUID, Long> ready = new HashMap<>();

    Scythes(BrawlPlugin plugin) {
        this.plugin = plugin;
        scythe = new NamespacedKey(plugin, "scythe");
        book = new NamespacedKey(plugin, "scythe_book");
        reaping = new NamespacedKey(plugin, "reaping");
        spewing = new NamespacedKey(plugin, "spewing");

        recipe(Tier.WOODEN, new RecipeChoice.MaterialChoice(Tag.PLANKS));
        recipe(Tier.STONE, new RecipeChoice.MaterialChoice(Material.COBBLESTONE));
        recipe(Tier.COPPER, new RecipeChoice.MaterialChoice(Material.COPPER_INGOT));
        recipe(Tier.IRON, new RecipeChoice.MaterialChoice(Material.IRON_INGOT));
        recipe(Tier.GOLDEN, new RecipeChoice.MaterialChoice(Material.GOLD_INGOT));
        recipe(Tier.DIAMOND, new RecipeChoice.MaterialChoice(Material.DIAMOND));
        recipe(Tier.NETHERITE, new RecipeChoice.MaterialChoice(Material.NETHERITE_INGOT));

        ShapedRecipe r = new ShapedRecipe(new NamespacedKey(plugin, "reaping"), book("reaping"));
        r.shape("EFE", "EBE", "EEE");
        r.setIngredient('E', Material.ENDER_PEARL);
        r.setIngredient('F', Material.FISHING_ROD);
        r.setIngredient('B', Material.BOOK);
        Bukkit.addRecipe(r);
        ShapedRecipe s = new ShapedRecipe(new NamespacedKey(plugin, "spewing"), book("spewing"));
        s.shape("RGR", "RBR", "RRR");
        s.setIngredient('R', Material.REDSTONE_BLOCK);
        s.setIngredient('G', Material.GHAST_TEAR);
        s.setIngredient('B', Material.BOOK);
        Bukkit.addRecipe(s);
    }

    private void recipe(Tier tier, RecipeChoice material) {
        ShapedRecipe r = new ShapedRecipe(new NamespacedKey(plugin, "scythe_" + tier.name().toLowerCase(Locale.ROOT)), item(tier));
        r.shape("MMM", "  S", " S ");
        r.setIngredient('M', material);
        r.setIngredient('S', Material.STICK);
        Bukkit.addRecipe(r);
    }

    ItemStack item(Tier tier) {
        ItemStack stack = new ItemStack(Material.valueOf(tier.name() + "_SWORD"));
        var meta = stack.getItemMeta();
        meta.displayName(Text.plain(tier.title + " Scythe", tier == Tier.NETHERITE ? NamedTextColor.DARK_PURPLE : NamedTextColor.WHITE));
        meta.lore(Text.wrap("A wide sweeping blade, slower than a sword.", "Takes Reaping and Spewing books in an anvil."));
        meta.setItemModel(new NamespacedKey("brawl", "scythe_" + tier.name().toLowerCase(Locale.ROOT)));
        meta.addAttributeModifier(Attribute.ATTACK_DAMAGE, new AttributeModifier(new NamespacedKey(plugin, "scythe_damage"),
                tier.damage - 1, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND));
        meta.addAttributeModifier(Attribute.ATTACK_SPEED, new AttributeModifier(new NamespacedKey(plugin, "scythe_speed"),
                -2.8, AttributeModifier.Operation.ADD_NUMBER, EquipmentSlotGroup.MAINHAND)); // 1.2 swings a second
        meta.getPersistentDataContainer().set(scythe, PersistentDataType.STRING, tier.name());
        stack.setItemMeta(meta);
        return stack;
    }

    ItemStack book(String kind) {
        ItemStack stack = new ItemStack(Material.PAPER);
        var meta = stack.getItemMeta();
        boolean reap = kind.equals("reaping");
        meta.displayName(Text.plain(reap ? "Book of Reaping" : "Book of Spewing", reap ? NamedTextColor.AQUA : NamedTextColor.RED));
        meta.lore(Text.wrap(reap ? "Hits pull the target toward you."
                : "Right-click to slash a blood blade that goes through shields. Costs 1 heart and some saturation.",
                "Combine with a Scythe in an anvil."));
        meta.setItemModel(new NamespacedKey("brawl", kind + "_book"));
        meta.getPersistentDataContainer().set(book, PersistentDataType.STRING, kind);
        stack.setItemMeta(meta);
        return stack;
    }

    boolean isScythe(ItemStack s) {
        return s != null && s.hasItemMeta() && s.getItemMeta().getPersistentDataContainer().has(scythe, PersistentDataType.STRING);
    }

    private boolean has(ItemStack s, NamespacedKey enchant) {
        return s.getItemMeta().getPersistentDataContainer().has(enchant, PersistentDataType.BYTE);
    }

    // Reaping and the wider sweep
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true) public void melee(EntityDamageByEntityEvent ev) {
        if (plugin.powers.abilityDamage || !(ev.getDamager() instanceof Player p) || !(ev.getEntity() instanceof LivingEntity t)) return;
        ItemStack held = p.getInventory().getItemInMainHand();
        if (!isScythe(held)) return;
        if (ev.getCause() == DamageCause.ENTITY_SWEEP_ATTACK) { ev.setCancelled(true); return; } // replaced below
        if (ev.getCause() != DamageCause.ENTITY_ATTACK || !plugin.weapons.fullHit(p)) return;
        var ratio = p.getAttribute(Attribute.SWEEPING_DAMAGE_RATIO);
        double sweep = 1 + ev.getDamage() * (ratio == null ? 0 : ratio.getValue());
        boolean pull = has(held, reaping);
        Bukkit.getScheduler().runTask(plugin, () -> {
            for (LivingEntity near : plugin.powers.enemies(p, t.getLocation(), 2.5)) {
                if (near.equals(t)) continue;
                plugin.powers.abilityDamage = true;
                try { near.damage(sweep, p); } finally { plugin.powers.abilityDamage = false; }
            }
            p.getWorld().spawnParticle(Particle.SWEEP_ATTACK, t.getLocation().add(0, 1, 0), 6, 1.5, 0.2, 1.5, 0);
            if (pull && !t.isDead()) {
                Vector to = p.getLocation().toVector().subtract(t.getLocation().toVector()).setY(0);
                if (to.lengthSquared() > 1) t.setVelocity(to.normalize().multiply(0.9).setY(0.35));
            }
        });
    }

    // Spewing: right-click to slash a blood blade
    @EventHandler public void slash(PlayerInteractEvent ev) {
        if (!ev.getAction().isRightClick() || ev.getHand() != EquipmentSlot.HAND || Relics.usingBlock(ev)) return;
        ItemStack held = ev.getItem();
        if (!isScythe(held) || !has(held, spewing)) return;
        Player p = ev.getPlayer();
        if (plugin.mythics.blocked(p) || plugin.powers.busy(p) || ready.getOrDefault(p.getUniqueId(), 0L) > System.currentTimeMillis()) return;
        if (p.getHealth() <= 2) { plugin.msg(p, "Not enough health", NamedTextColor.RED); return; }
        ready.put(p.getUniqueId(), System.currentTimeMillis() + 1500);
        p.setHealth(p.getHealth() - 2);
        if (p.getSaturation() >= 2) p.setSaturation(p.getSaturation() - 2);
        else { p.setSaturation(0); p.setFoodLevel(Math.max(0, p.getFoodLevel() - 2)); }
        p.swingMainHand();
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.6f);
        blade(p);
    }

    private void blade(Player p) {
        Location at = p.getEyeLocation().subtract(0, 0.3, 0);
        Vector dir = at.getDirection();
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());
        if (side.lengthSquared() < 0.01) side = new Vector(1, 0, 0);
        Vector across = side.normalize();
        Set<UUID> done = new HashSet<>();
        new BukkitRunnable() {
            int step = 0;
            @Override public void run() {
                at.add(dir);
                if (step++ >= 12 || !p.isOnline() || !at.getBlock().isPassable()) { cancel(); return; }
                for (double o = -1.2; o <= 1.2; o += 0.2) // crescent shape
                    at.getWorld().spawnParticle(Particle.DAMAGE_INDICATOR,
                            at.clone().add(across.clone().multiply(o)).subtract(dir.clone().multiply(o * o * 0.5)), 1, 0, 0, 0, 0);
                for (LivingEntity t : plugin.powers.enemies(p, at, 1.3)) {
                    if (!done.add(t.getUniqueId())) continue;
                    if (t instanceof Player o) o.clearActiveItem(); // goes through shields
                    t.setNoDamageTicks(0);
                    plugin.powers.abilityDamage = true;
                    try { t.damage(6, p); } finally { plugin.powers.abilityDamage = false; }
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    ItemStack scythe(String tier) { return item(Tier.valueOf(tier)); }

    /** The enchanting table can also grant Reaping and Spewing; better slots give better odds. */
    @EventHandler(ignoreCancelled = true) public void table(org.bukkit.event.enchantment.EnchantItemEvent ev) {
        if (!isScythe(ev.getItem())) return;
        double chance = 0.15 + ev.whichButton() * 0.15; // 15%, 30%, 45%
        ItemStack item = ev.getItem();
        Player p = ev.getEnchanter();
        for (NamespacedKey key : new NamespacedKey[]{reaping, spewing}) {
            if (has(item, key) || Math.random() >= chance) continue;
            var meta = item.getItemMeta();
            meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            List<Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
            String name = key == reaping ? "Reaping" : "Spewing";
            lore.add(Text.plain(name, NamedTextColor.GRAY));
            meta.lore(lore);
            item.setItemMeta(meta);
            p.sendMessage(Component.text("Your Scythe also gained " + name + "!", NamedTextColor.LIGHT_PURPLE));
        }
    }

    @EventHandler public void anvil(PrepareAnvilEvent ev) {
        ItemStack base = ev.getInventory().getItem(0), add = ev.getInventory().getItem(1);
        if (!isScythe(base) || add == null || !add.hasItemMeta()) return;
        String kind = add.getItemMeta().getPersistentDataContainer().get(book, PersistentDataType.STRING);
        if (kind == null) return;
        NamespacedKey key = kind.equals("reaping") ? reaping : spewing;
        if (has(base, key)) return;
        ItemStack out = base.clone();
        var meta = out.getItemMeta();
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        List<Component> lore = new ArrayList<>(meta.lore() == null ? List.of() : meta.lore());
        lore.add(Text.plain(kind.equals("reaping") ? "Reaping" : "Spewing", NamedTextColor.GRAY));
        meta.lore(lore);
        out.setItemMeta(meta);
        ev.setResult(out);
        ev.getView().setRepairCost(5);
    }

    /** A smithing-table upgrade of a diamond Scythe stays a Scythe. */
    @EventHandler public void smith(PrepareSmithingEvent ev) {
        ItemStack base = ev.getInventory().getItem(1);
        if (!isScythe(base) || ev.getResult() == null || ev.getResult().getType() != Material.NETHERITE_SWORD) return;
        ItemStack out = item(Tier.NETHERITE);
        var from = base.getItemMeta();
        var to = out.getItemMeta();
        from.getEnchants().forEach((Enchantment e, Integer level) -> to.addEnchant(e, level, true));
        List<Component> lore = new ArrayList<>(to.lore());
        for (NamespacedKey key : new NamespacedKey[]{reaping, spewing}) {
            if (!from.getPersistentDataContainer().has(key, PersistentDataType.BYTE)) continue;
            to.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
            lore.add(Text.plain(key == reaping ? "Reaping" : "Spewing", NamedTextColor.GRAY));
        }
        to.lore(lore);
        out.setItemMeta(to);
        ev.setResult(out);
    }

    /** Crafting-grid repair would turn two scythes into a plain sword, so block it. */
    @EventHandler public void repair(PrepareItemCraftEvent ev) {
        if (!ev.isRepair()) return;
        for (ItemStack s : ev.getInventory().getMatrix())
            if (isScythe(s)) { ev.getInventory().setResult(null); return; }
    }

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p) || !p.isOp() || args.length != 1) return false;
        String what = args[0].toLowerCase(Locale.ROOT);
        if (what.equals("reaping") || what.equals("spewing")) Economy.give(p, book(what));
        else {
            Tier tier = Arrays.stream(Tier.values()).filter(t -> t.title.equalsIgnoreCase(what)).findFirst().orElse(null);
            if (tier == null) return false;
            Economy.give(p, item(tier));
        }
        return true;
    }
}

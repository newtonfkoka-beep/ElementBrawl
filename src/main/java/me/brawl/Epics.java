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
import org.bukkit.event.enchantment.EnchantItemEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.inventory.*;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;

/** Epic items, the apple recipe and cap, and the /mythics list. */
public class Epics implements Listener, CommandExecutor {
    private static final String[] IDS = {"refresher", "lotus", "madness", "blink", "piercing", "waterbook"};
    private static final String[] NAMES = {"Refresher", "Healing Lotus", "Helmet of Madness", "Blink Dagger", "Piercing Light", "Water Protection"};
    private static final int[] COOLDOWN = {600, 90, 90, 60};
    private static final String[][] DETAIL = {
        {"Right-click or /item 1.", "Instantly resets your power and Aghanim cooldowns.", "Cooldown: 10 minutes."},
        {"Right-click or /item 2.", "Plants a lotus that heals you and teammates within 5 blocks for 10 seconds.", "Cooldown: 90s."},
        {"Wear it (right-click or /item 3).", "For 15s: double attack speed, but your abilities are silenced.", "Then it becomes a normal iron helmet."},
        {"Right-click or /item 4.", "Throw it and teleport where it lands. Gives Speed I and 20% attack speed for 5s. Fails if a player hit you in the last 5s.", "Cooldown: 60s."},
        {"Arrows ignore creep armour and cut a player's armour by 20% for 5s.", "Cannot have Multishot."},
        {"Put in an anvil with armour.", "Less drowning and Hydro damage. Stacks to level IV.", "Lets cursed Pyro players swim."}};

    private final BrawlPlugin plugin;
    private final NamespacedKey epic, arrow, dagger, madness, dash, shred;
    final NamespacedKey water;
    private final Map<String, Long> ready = new HashMap<>();
    private final Map<UUID, Long> tagged = new HashMap<>();

    Epics(BrawlPlugin plugin) {
        this.plugin = plugin;
        epic = new NamespacedKey(plugin, "epic");
        arrow = new NamespacedKey(plugin, "piercing_arrow");
        dagger = new NamespacedKey(plugin, "blink_throw");
        madness = new NamespacedKey(plugin, "madness");
        dash = new NamespacedKey(plugin, "blink_speed");
        shred = new NamespacedKey(plugin, "shred");
        water = new NamespacedKey(plugin, "water_protection");
        recipe("refresher", item(0), "ADA/DND/ADA", 'A', Material.AMETHYST_BLOCK, 'D', Material.DIAMOND, 'N', Material.NETHER_STAR);
        recipe("lotus", item(1), "EPE/PGP/EPE", 'E', Material.EMERALD, 'P', Material.PINK_PETALS, 'G', Material.GOLDEN_APPLE);
        recipe("madness", item(2), "BRB/RHR/BRB", 'B', Material.BLAZE_POWDER, 'R', Material.REDSTONE_BLOCK, 'H', Material.IRON_HELMET);
        recipe("blink", item(3), "EDE/DSD/EDE", 'E', Material.ENDER_PEARL, 'D', Material.DIAMOND, 'S', Material.IRON_SWORD);
        recipe("piercing", item(4), "DGD/GCG/DGD", 'D', Material.DIAMOND, 'G', Material.GLOWSTONE, 'C', Material.CROSSBOW);
        recipe("waterbook", item(5), "PPP/PBP/PPP", 'P', Material.PRISMARINE_CRYSTALS, 'B', Material.BOOK);
        recipe("god_apple", new ItemStack(Material.ENCHANTED_GOLDEN_APPLE), "GDG/DAD/GDG", 'G', Material.GOLD_BLOCK, 'D', Material.DIAMOND_BLOCK, 'A', Material.GOLDEN_APPLE);
    }

    private void recipe(String id, ItemStack result, String shape, Object... keys) {
        ShapedRecipe r = new ShapedRecipe(new NamespacedKey(plugin, id), result);
        r.shape(shape.split("/"));
        for (int i = 0; i < keys.length; i += 2) r.setIngredient((Character) keys[i], (Material) keys[i + 1]);
        Bukkit.addRecipe(r);
    }

    ItemStack item(int i) {
        ItemStack stack = new ItemStack(i == 4 ? Material.CROSSBOW : i == 2 ? Material.IRON_HELMET : Material.PAPER);
        var meta = stack.getItemMeta();
        meta.displayName(Component.text(NAMES[i], NamedTextColor.LIGHT_PURPLE));
        meta.lore(Text.wrap(DETAIL[i]));
        meta.setMaxStackSize(1);
        if (i == 2) meta.addEnchant(Enchantment.PROTECTION, 2, true);
        if (i != 4 && i != 2) meta.setItemModel(new NamespacedKey("brawl", IDS[i]));
        meta.getPersistentDataContainer().set(epic, PersistentDataType.STRING, IDS[i]);
        stack.setItemMeta(meta);
        return stack;
    }

    private String id(ItemStack s) {
        return s == null || !s.hasItemMeta() ? null : s.getItemMeta().getPersistentDataContainer().get(epic, PersistentDataType.STRING);
    }

    private void modify(Player p, Attribute attribute, NamespacedKey key, double amount, AttributeModifier.Operation op, long ticks) {
        var a = p.getAttribute(attribute);
        if (a == null) return;
        a.removeModifier(key);
        a.addTransientModifier(new AttributeModifier(key, amount, op));
        Bukkit.getScheduler().runTaskLater(plugin, () -> a.removeModifier(key), ticks);
    }

    void use(Player p, int i) {
        if (p.isDead() || p.getGameMode() == GameMode.SPECTATOR || plugin.powers.busy(p) || plugin.mythics.stunned(p)) return;
        if (Arrays.stream(p.getInventory().getContents()).noneMatch(s -> IDS[i].equals(id(s)))) {
            plugin.msg(p, "You don't have " + NAMES[i], NamedTextColor.RED);
            return;
        }
        if (i == 2) { equip(p); return; }
        String key = p.getUniqueId() + IDS[i];
        long now = System.currentTimeMillis(), left = ready.getOrDefault(key, 0L) - now;
        if (left > 0) { plugin.msg(p, NAMES[i] + " ready in " + (left / 1000 + 1) + "s", NamedTextColor.RED); return; }
        if (i == 3 && now - tagged.getOrDefault(p.getUniqueId(), 0L) < 5000) {
            plugin.msg(p, "You were hit by a player in the last 5s", NamedTextColor.RED);
            return;
        }
        ready.put(key, now + COOLDOWN[i] * 1000L);
        switch (i) {
            case 0 -> {
                plugin.ready.remove(p.getUniqueId());
                plugin.mythics.refresh(p);
                p.getWorld().spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 120, 0.5, 1, 0.5, 0.2);
                p.playSound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.5f);
            }
            case 1 -> lotus(p);
                        default -> {
                Snowball ball = p.launchProjectile(Snowball.class, p.getLocation().getDirection().multiply(2));
                ball.setItem(item(3));
                ball.getPersistentDataContainer().set(dagger, PersistentDataType.BYTE, (byte) 1);
            }
        }
    }

    private void lotus(Player p) {
        Location c = p.getLocation().clone();
        ItemDisplay flower = c.getWorld().spawn(c.clone().add(0, 0.6, 0), ItemDisplay.class, d -> {
            d.setItemStack(item(1));
            d.setBillboard(Display.Billboard.CENTER);
            d.setPersistent(false);
        });
        for (int i = 0; i < 10; i++) Bukkit.getScheduler().runTaskLater(plugin, () -> {
            c.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, c, 60, 2.5, 0.5, 2.5, 0);
            for (Player o : c.getWorld().getPlayers())
                if (Powers.ally(p, o) && o.getLocation().distanceSquared(c) <= 25) Powers.heal(o, 1);
        }, i * 20L);
        Bukkit.getScheduler().runTaskLater(plugin, flower::remove, 200L);
    }

    private void equip(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < 36; i++) {
            if (!"madness".equals(id(inv.getItem(i)))) continue;
            ItemStack old = inv.getHelmet();
            inv.setHelmet(inv.getItem(i));
            inv.setItem(i, old);
            return;
        }
    }

    /** Starts the 15s when first worn, then turns the helmet into a plain iron helmet. */
    void madnessTick(Player p) {
        NamespacedKey until = new NamespacedKey(plugin, "mad_until");
        long now = System.currentTimeMillis();
        var inv = p.getInventory();
        ItemStack head = inv.getHelmet();
        boolean wearing = false;
        if ("madness".equals(id(head))) {
            var meta = head.getItemMeta();
            Long end = meta.getPersistentDataContainer().get(until, PersistentDataType.LONG);
            if (end == null) {
                end = now + 15_000;
                meta.getPersistentDataContainer().set(until, PersistentDataType.LONG, end);
                head.setItemMeta(meta);
                inv.setHelmet(head);
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1f, 1.4f);
            }
            wearing = end > now;
        }
        var speed = p.getAttribute(Attribute.ATTACK_SPEED);
        if (speed != null) {
            if (!wearing) speed.removeModifier(madness);
            else if (speed.getModifier(madness) == null)
                speed.addTransientModifier(new AttributeModifier(madness, 1.0, AttributeModifier.Operation.MULTIPLY_SCALAR_1));
        }
        if (wearing) {
            plugin.mythics.silenceSelf(p, 500);
            p.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, p.getLocation().add(0, 2.2, 0), 1, 0.2, 0.1, 0.2, 0);
        }
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!"madness".equals(id(s))) continue;
            Long end = s.getItemMeta().getPersistentDataContainer().get(until, PersistentDataType.LONG);
            if (end != null && end <= now) inv.setItem(i, new ItemStack(Material.IRON_HELMET));
        }
    }

    @EventHandler public void rightClick(PlayerInteractEvent ev) {
        if (!ev.getAction().isRightClick()) return;
        String id = id(ev.getItem());
        if (id == null || id.equals("piercing") || id.equals("madness") || Relics.usingBlock(ev)) return;
        ev.setCancelled(true);
        int i = Arrays.asList(IDS).indexOf(id);
        if (i >= 0 && i < 4) use(ev.getPlayer(), i);
    }

    @EventHandler public void blinkLand(ProjectileHitEvent ev) {
        if (!ev.getEntity().getPersistentDataContainer().has(dagger, PersistentDataType.BYTE)
                || !(ev.getEntity().getShooter() instanceof Player p) || !p.isOnline() || p.isDead()) return;
        if (!p.getWorld().equals(ev.getEntity().getWorld()) || System.currentTimeMillis() - tagged.getOrDefault(p.getUniqueId(), 0L) < 5000) return;
        Location to = ev.getEntity().getLocation();
        if (ev.getHitBlockFace() != null) to.add(ev.getHitBlockFace().getDirection().multiply(0.6));
        to.setDirection(p.getLocation().getDirection());
        if (!to.getWorld().getWorldBorder().isInside(to) || !to.getBlock().isPassable() || !to.clone().add(0, 1, 0).getBlock().isPassable()) return;
        p.getWorld().spawnParticle(Particle.PORTAL, p.getLocation().add(0, 1, 0), 80, 0.4, 0.8, 0.4, 0.5);
        p.teleport(to);
        p.setFallDistance(0);
        p.getWorld().spawnParticle(Particle.PORTAL, to.clone().add(0, 1, 0), 80, 0.4, 0.8, 0.4, 0.5);
        p.getWorld().playSound(to, Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1.2f);
        Powers.effect(p, PotionEffectType.SPEED, 5, 1);
        modify(p, Attribute.ATTACK_SPEED, dash, 0.2, AttributeModifier.Operation.MULTIPLY_SCALAR_1, 100L);
    }

    @EventHandler public void shoot(EntityShootBowEvent ev) {
        if ("piercing".equals(id(ev.getBow()))) ev.getProjectile().getPersistentDataContainer().set(arrow, PersistentDataType.BYTE, (byte) 1);
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true) public void damage(EntityDamageByEntityEvent ev) {
        Entity source = ev.getDamager() instanceof Projectile shot && shot.getShooter() instanceof Entity e ? e : ev.getDamager();
        if (ev.getEntity() instanceof Player victim) {
            if (source instanceof Player attacker && !attacker.equals(victim)) tagged.put(victim.getUniqueId(), System.currentTimeMillis());
        }
        if (!ev.getDamager().getPersistentDataContainer().has(arrow, PersistentDataType.BYTE)) return;
        if (ev.getEntity() instanceof Player victim)
            modify(victim, Attribute.ARMOR, shred, -0.2, AttributeModifier.Operation.MULTIPLY_SCALAR_1, 100L);
        else if (ev.getEntity().getPersistentDataContainer().has(new NamespacedKey(plugin, "creep"), PersistentDataType.INTEGER)
                && ev.isApplicable(EntityDamageEvent.DamageModifier.ARMOR))
            ev.setDamage(EntityDamageEvent.DamageModifier.ARMOR, 0);
    }

    @EventHandler public void noMultishot(PrepareAnvilEvent ev) {
        if ("piercing".equals(id(ev.getResult())) && ev.getResult().containsEnchantment(Enchantment.MULTISHOT)) ev.setResult(null);
    }

    @EventHandler public void noMultishotTable(EnchantItemEvent ev) {
        if ("piercing".equals(id(ev.getItem()))) ev.getEnchantsToAdd().remove(Enchantment.MULTISHOT);
    }

    /** Water Protection is applied like an enchantment in an anvil. */
    @EventHandler public void anvil(PrepareAnvilEvent ev) {
        ItemStack armour = ev.getInventory().getItem(0), book = ev.getInventory().getItem(1);
        if (armour == null || !"waterbook".equals(id(book))) return;
        if (!armour.getType().name().matches(".*_(HELMET|CHESTPLATE|LEGGINGS|BOOTS)")) return;
        ItemStack out = armour.clone();
        var meta = out.getItemMeta();
        int level = meta.getPersistentDataContainer().getOrDefault(water, PersistentDataType.INTEGER, 0) + 1;
        if (level > 4) return;
        meta.getPersistentDataContainer().set(water, PersistentDataType.INTEGER, level);
        meta.lore(List.of(Component.text("Water Protection " + level, NamedTextColor.GRAY)));
        out.setItemMeta(meta);
        ev.setResult(out);
        ev.getView().setRepairCost(5);
    }

    // ---- enchanted golden apples: max 16 carried ----

    private int apples(Player p) {
        int n = 0;
        for (ItemStack s : p.getInventory().getContents())
            if (s != null && s.getType() == Material.ENCHANTED_GOLDEN_APPLE) n += s.getAmount();
        return n;
    }

    @EventHandler public void pickup(EntityPickupItemEvent ev) {
        ItemStack s = ev.getItem().getItemStack();
        if (ev.getEntity() instanceof Player p && s.getType() == Material.ENCHANTED_GOLDEN_APPLE && apples(p) + s.getAmount() > 16) ev.setCancelled(true);
    }

    @EventHandler public void craft(CraftItemEvent ev) {
        if (ev.getRecipe().getResult().getType() == Material.ENCHANTED_GOLDEN_APPLE && apples((Player) ev.getWhoClicked()) >= 16) ev.setCancelled(true);
    }

    void capApples(Player p) {
        int extra = apples(p) - 16;
        for (int i = 0; i < p.getInventory().getSize() && extra > 0; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (s == null || s.getType() != Material.ENCHANTED_GOLDEN_APPLE) continue;
            int take = Math.min(extra, s.getAmount());
            ItemStack spill = s.clone();
            spill.setAmount(take);
            s.setAmount(s.getAmount() - take);
            p.getInventory().setItem(i, s);
            p.getWorld().dropItemNaturally(p.getLocation(), spill);
            extra -= take;
        }
    }

    // ---- /mythics, /item, /epic ----

    @Override public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (!(sender instanceof Player p)) return false;
        switch (cmd.getName()) {
            case "item" -> {
                if (args.length != 1 || !args[0].matches("[1-6]")) return false;
                int n = Integer.parseInt(args[0]);
                if (n > 4) plugin.relics.active(p, n);
                else use(p, n - 1);
            }
            case "epic" -> {
                int i = args.length == 1 ? Arrays.asList(IDS).indexOf(args[0]) : -1;
                if (!p.isOp() || i < 0) return false;
                Economy.give(p, item(i));
            }
            default -> { return false; }
        }
        return true;
    }
}

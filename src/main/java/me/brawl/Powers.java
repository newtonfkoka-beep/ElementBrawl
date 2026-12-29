package me.brawl;

import java.util.*;
import java.util.function.Consumer;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.*;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

public class Powers {
    private final BrawlPlugin plugin;
    final Set<UUID> untouchable = new HashSet<>(), shielded = new HashSet<>(), flying = new HashSet<>();
    boolean abilityDamage; // stops melee passives from firing on ability hits

    Powers(BrawlPlugin plugin) { this.plugin = plugin; }

    boolean busy(Player p) { return untouchable.contains(p.getUniqueId()); }

    void cleanup(Player p) {
        untouchable.remove(p.getUniqueId());
        shielded.remove(p.getUniqueId());
        if (flying.remove(p.getUniqueId())) { p.setFlying(false); p.setAllowFlight(false); }
        var kb = p.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
        if (kb != null) kb.setBaseValue(0);
    }

    static void effect(LivingEntity t, PotionEffectType type, int seconds, int level) {
        t.addPotionEffect(new PotionEffect(type, seconds * 20, level - 1));
    }

    static void heal(LivingEntity t, double hearts) {
        var max = t.getAttribute(Attribute.MAX_HEALTH);
        if (!t.isDead() && max != null) t.setHealth(Math.min(max.getValue(), t.getHealth() + hearts * 2));
    }

    static boolean ally(Player a, Entity b) {
        if (!(b instanceof Player o)) return false;
        var team = Bukkit.getScoreboardManager().getMainScoreboard().getEntryTeam(a.getName());
        return a.equals(o) || (team != null && team.hasEntry(o.getName()));
    }

    static boolean enemy(Player p, Entity t) {
        if (!(t instanceof LivingEntity) || t instanceof ArmorStand || t.equals(p) || ally(p, t)) return false;
        return !(t instanceof Player o) || o.getGameMode() == GameMode.SURVIVAL || o.getGameMode() == GameMode.ADVENTURE;
    }

    List<LivingEntity> enemies(Player p, Location at, double r) {
        return at.getWorld().getNearbyEntities(at, r, r, r).stream().filter(t -> enemy(p, t)).map(t -> (LivingEntity) t).toList();
    }

    void hit(Player p, LivingEntity t, double hearts) {
        Element mine = plugin.element(p);
        double amount = hearts * 2 * plugin.progress.damageFactor(p);
        if (mine != null) {
            Location mid = t.getLocation().add(0, 1, 0);
            t.getWorld().spawnParticle(mine.particle, mid, 30, 0.4, 0.6, 0.4, 0.1);
            t.getWorld().spawnParticle(accent(mine), mid, 12, 0.5, 0.6, 0.5, 0.1);
            t.getWorld().playSound(mid, Sound.ENTITY_PLAYER_ATTACK_CRIT, 0.7f, 1.2f);
        }
        if (t instanceof Player o) {
            Element theirs = plugin.element(o);
            if (theirs != null && theirs.weakTo() == mine) amount *= 1.1;
        }
        abilityDamage = true;
        try { t.damage(amount, p); } finally { abilityDamage = false; }
    }

    private LivingEntity aimed(Player p, double range) {
        RayTraceResult r = p.getWorld().rayTrace(p.getEyeLocation(), p.getEyeLocation().getDirection(), range,
                FluidCollisionMode.NEVER, true, 0.5, t -> enemy(p, t));
        return r != null && r.getHitEntity() instanceof LivingEntity l ? l : null;
    }

    private Location aimPoint(Player p, double range) {
        RayTraceResult r = p.rayTraceBlocks(range);
        return r != null ? r.getHitPosition().toLocation(p.getWorld())
                : p.getEyeLocation().add(p.getEyeLocation().getDirection().multiply(range));
    }

    private void burst(Player p, Element e, Location at, double radius, double hearts, Consumer<LivingEntity> extra) {
        at.getWorld().spawnParticle(e.particle, at, 80, radius / 2, 0.5, radius / 2, 0.05);
        at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.3f);
        for (LivingEntity t : enemies(p, at, radius)) { hit(p, t, hearts); extra.accept(t); }
    }

    /** Runs step every 2 ticks, stopping early if the caster leaves, dies or changes world. */
    private void repeat(Player p, int times, Consumer<Integer> step, Runnable end) {
        World world = p.getWorld();
        new org.bukkit.scheduler.BukkitRunnable() {
            int i = 0;
            @Override public void run() {
                if (i >= times || !p.isOnline() || p.isDead() || !p.getWorld().equals(world)) { cancel(); end.run(); return; }
                step.accept(i++);
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    private void dash(Player p, Element e, double power, double hearts, Consumer<LivingEntity> extra) {
        p.setVelocity(p.getLocation().getDirection().multiply(power).setY(0.25));
        Set<UUID> done = new HashSet<>();
        repeat(p, 5, i -> {
            p.getWorld().spawnParticle(e.particle, p.getLocation().add(0, 1, 0), 15, 0.3, 0.5, 0.3, 0.02);
            for (LivingEntity t : enemies(p, p.getLocation(), 2))
                if (done.add(t.getUniqueId())) { hit(p, t, hearts); extra.accept(t); }
        }, () -> {});
    }

    private void slam(Player p, Element e, double up, double radius, double hearts, Consumer<LivingEntity> extra) {
        p.setVelocity(new Vector(0, up, 0));
        repeat(p, 8, i -> {
            if (i == 5) p.setVelocity(new Vector(0, -2, 0));
        }, () -> {
            if (!p.isOnline() || p.isDead()) return;
            p.setFallDistance(0);
            burst(p, e, p.getLocation(), radius, hearts, extra);
        });
    }

    private void beam(Player p, Element e, double hearts) {
        Location eye = p.getEyeLocation();
        LivingEntity t = aimed(p, 20);
        double length = t != null ? eye.distance(t.getEyeLocation()) : eye.distance(aimPoint(p, 20));
        for (double d = 1; d < length; d += 0.5)
            p.getWorld().spawnParticle(e.particle, eye.clone().add(eye.getDirection().multiply(d)), 1, 0, 0, 0, 0);
        p.getWorld().playSound(eye, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 1.5f);
        if (t != null) hit(p, t, hearts);
    }

    private void pull(Entity who, Location to) {
        Vector v = to.toVector().subtract(who.getLocation().toVector());
        if (v.lengthSquared() > 0.01) who.setVelocity(v.normalize().multiply(Math.min(2.2, v.length() / 5)).add(new Vector(0, 0.35, 0)));
    }

    /** Rising spiral on every cast, plus expanding rings for ultimates. */
    void fx(Player p, Element e, boolean ultimate) {
        repeat(p, ultimate ? 16 : 8, i -> {
            Location base = p.getLocation();
            for (int arm = 0; arm < 3; arm++) {
                double a = i * 0.7 + arm * 2 * Math.PI / 3;
                p.getWorld().spawnParticle(e.particle, base.clone().add(Math.cos(a), i * (ultimate ? 0.16 : 0.25), Math.sin(a)), 3, 0.05, 0.05, 0.05, 0.01);
            }
            if (ultimate) for (int d = 0; d < 360; d += 15) {
                double a = Math.toRadians(d), r = 0.5 + i * 0.4;
                p.getWorld().spawnParticle(e.particle, base.clone().add(r * Math.cos(a), 0.1, r * Math.sin(a)), 1, 0, 0, 0, 0);
            }
        }, () -> {});
    }

    private void grapple(Player p, Location to) {
        Vector v = to.toVector().subtract(p.getLocation().toVector());
        if (v.lengthSquared() < 0.01) return;
        p.setVelocity(v.clone().normalize().multiply(Math.min(3.6, 1 + v.length() / 12)).add(new Vector(0, 0.55, 0)));
        for (double d = 0; d < v.length(); d += 0.5)
            p.getWorld().spawnParticle(Particle.COMPOSTER, p.getEyeLocation().add(v.clone().normalize().multiply(d)), 2, 0.05, 0.05, 0.05, 0);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_TRIDENT_RIPTIDE_2, 1f, 1.2f);
        // soft landing after a long swing
        repeat(p, 30, i -> p.setFallDistance(0), () -> {});
    }

    private static Particle accent(Element e) {
        return switch (e) {
            case EMBER -> Particle.LAVA; case TIDE -> Particle.BUBBLE_POP; case THORN -> Particle.COMPOSTER;
            case VOLT -> Particle.FIREWORK; case GALE -> Particle.SWEEP_ATTACK; case STONE -> Particle.CRIT;
            case DAWN -> Particle.WAX_ON; case UMBRA -> Particle.LARGE_SMOKE; case ARCANE -> Particle.ENCHANT;
            case WYRM -> Particle.WITCH;
        };
    }

    boolean cast(Player p, Element e, int slot) {
        p.getWorld().spawnParticle(accent(e), p.getLocation().add(0, 1, 0), 40, 0.8, 0.8, 0.8, 0.1);
        if (e == Element.UMBRA) effect(p, PotionEffectType.HASTE, 5, 2);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_EVOKER_CAST_SPELL, 1f, 1f);
        if (slot == 2) return ultimate(p, e);
        boolean first = slot == 0;
        switch (e) {
            case EMBER -> {
                if (!first) dash(p, e, 1.6, 2, t -> {});
                else { LivingEntity t = aimed(p, 8); if (t == null) return false; hit(p, t, 3); t.setFireTicks(60); }
            }
            case TIDE -> {
                if (first) {
                    Location at = p.getLocation().add(p.getLocation().getDirection().multiply(3));
                    burst(p, e, at, 3, 2, t -> {
                        t.setVelocity(p.getLocation().getDirection().multiply(1).setY(0.4));
                        effect(t, PotionEffectType.SLOWNESS, 3, 2);
                    });
                } else {
                    var r = p.getWorld().rayTraceEntities(p.getEyeLocation(), p.getEyeLocation().getDirection(), 10, 0.5, t -> !t.equals(p) && ally(p, t));
                    Player t = r != null && r.getHitEntity() instanceof Player o ? o : p;
                    shielded.add(t.getUniqueId());
                    Bukkit.getScheduler().runTaskLater(plugin, () -> shielded.remove(t.getUniqueId()), 160L);
                }
            }
            case THORN -> {
                if (first) {
                    LivingEntity t = aimed(p, 20);
                    if (t != null) pull(t, p.getLocation());
                    else if (p.rayTraceBlocks(45) != null) grapple(p, aimPoint(p, 45));
                    else return false;
                } else {
                    Location at = aimPoint(p, 15);
                    p.getWorld().spawnParticle(e.particle, at, 50, 2, 1, 2, 0);
                    for (LivingEntity t : enemies(p, at, 5)) { pull(t, at); effect(t, PotionEffectType.SLOWNESS, 4, 3); }
                }
            }
            case VOLT -> {
                if (first) beam(p, e, 3);
                else { p.setVelocity(p.getLocation().getDirection().setY(0).normalize().multiply(1.5).setY(0.2)); effect(p, PotionEffectType.SPEED, 4, 2); }
            }
            case GALE -> { if (first) dash(p, e, 1.8, 2.5, t -> {}); else slam(p, e, 1.3, 4, 3, t -> {}); }
            case STONE -> {
                if (first) dash(p, e, 1.4, 2, t -> effect(t, PotionEffectType.SLOWNESS, 2, 5));
                else {
                    boolean[] given = {false};
                    slam(p, e, 0.7, 4, 2.5, t -> { if (!given[0]) { effect(p, PotionEffectType.ABSORPTION, 8, 2); given[0] = true; } });
                }
            }
            case DAWN -> {
                if (first) {
                    p.getWorld().spawnParticle(e.particle, p.getLocation().add(0, 1, 0), 60, 3, 1, 3, 0);
                    for (Player o : p.getWorld().getPlayers())
                        if (ally(p, o) && o.getLocation().distanceSquared(p.getLocation()) <= 36) heal(o, 3);
                } else repeat(p, 9, i -> { if (i % 4 == 0) beam(p, e, 1.5); }, () -> {});
            }
            case UMBRA -> {
                if (first) { LivingEntity t = aimed(p, 16); if (t == null) return false; pull(t, p.getLocation()); }
                else {
                    p.getWorld().playSound(p.getLocation(), Sound.ENTITY_WARDEN_SONIC_BOOM, 1f, 1f);
                    burst(p, e, p.getLocation().add(p.getLocation().getDirection().multiply(4)), 4, 3, t -> effect(t, PotionEffectType.GLOWING, 4, 1));
                }
            }
            case ARCANE -> {
                if (first) {
                    burst(p, e, aimPoint(p, 25), 3.5, 3, t -> {});
                    p.setVelocity(p.getLocation().getDirection().multiply(-0.9).setY(0.4));
                } else beam(p, e, 2);
            }
            case WYRM -> {
                if (first) dash(p, e, 1.3, 2, t -> {});
                else {
                    LivingEntity t = aimed(p, 18);
                    if (t == null) return false;
                    hit(p, t, 1);
                    t.setVelocity(p.getLocation().getDirection().setY(0).normalize().multiply(2.5).setY(0.8));
                    effect(t, PotionEffectType.BLINDNESS, 3, 1);
                }
            }
        }
        return true;
    }

    private boolean ultimate(Player p, Element e) {
        UUID id = p.getUniqueId();
        switch (e) {
            case EMBER -> slam(p, e, 1.4, 5, 5, t -> t.setFireTicks(100));
            case TIDE -> {
                for (Player o : p.getWorld().getPlayers())
                    if (ally(p, o) && o.getLocation().distanceSquared(p.getLocation()) <= 49) heal(o, 4);
                burst(p, e, p.getLocation(), 7, 1, t -> effect(t, PotionEffectType.SLOWNESS, 4, 4));
            }
            case THORN -> burst(p, e, p.getLocation(), 10, 1, t -> { effect(t, PotionEffectType.POISON, 6, 2); effect(t, PotionEffectType.GLOWING, 6, 1); });
            case VOLT -> repeat(p, 24, i -> { if (i % 8 == 0) dash(p, e, 1.6, 2, t -> {}); }, () -> {});
            case GALE -> {
                Location at = p.getLocation();
                Vector step = at.getDirection().setY(0).normalize();
                Set<UUID> done = new HashSet<>();
                repeat(p, 20, i -> {
                    at.add(step);
                    p.getWorld().spawnParticle(e.particle, at.clone().add(0, 1.5, 0), 40, 1, 1.5, 1, 0.05);
                    for (LivingEntity t : enemies(p, at, 2.5))
                        if (done.add(t.getUniqueId())) { hit(p, t, 3); t.setVelocity(new Vector(0, 1.2, 0)); }
                }, () -> {});
            }
            case STONE -> {
                Location c = p.getLocation();
                List<Player> caged = new ArrayList<>(c.getWorld().getPlayers().stream()
                        .filter(o -> (o.equals(p) || enemy(p, o)) && o.getLocation().distanceSquared(c) <= 49).toList());
                repeat(p, 100, i -> {
                    for (int a = 0; a < 360; a += 12)
                        c.getWorld().spawnParticle(e.particle, c.clone().add(7 * Math.cos(Math.toRadians(a)), 1, 7 * Math.sin(Math.toRadians(a))), 1);
                    for (Player o : caged)
                        if (o.isOnline() && !o.isDead() && o.getWorld().equals(c.getWorld()) && o.getLocation().distanceSquared(c) > 49)
                            o.setVelocity(c.toVector().subtract(o.getLocation().toVector()).normalize().multiply(0.8).setY(0.2));
                }, () -> {});
            }
            case DAWN -> {
                untouchable.add(id);
                repeat(p, 50, i -> {
                    p.getWorld().spawnParticle(e.particle, p.getLocation().add(0, 1, 0), 20, 1, 1, 1, 0.01);
                    if (i % 10 == 0) for (Player o : p.getWorld().getPlayers())
                        if (ally(p, o) && o.getLocation().distanceSquared(p.getLocation()) <= 64) heal(o, 1);
                }, () -> untouchable.remove(id));
            }
            case UMBRA -> {
                effect(p, PotionEffectType.INVISIBILITY, 3, 1);
                effect(p, PotionEffectType.SPEED, 3, 2);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (p.isOnline() && !p.isDead()) burst(p, e, p.getLocation(), 4, 5, t -> {});
                }, 60L);
            }
            case ARCANE -> {
                LivingEntity t = aimed(p, 20);
                if (!(t instanceof Player o)) return false;
                Element other = plugin.element(o);
                if (other == null || other == Element.ARCANE) return false;
                return ultimate(p, other);
            }
            case WYRM -> {
                effect(p, PotionEffectType.STRENGTH, 8, 1);
                effect(p, PotionEffectType.RESISTANCE, 8, 1);
                if (!p.getAllowFlight()) { flying.add(id); p.setAllowFlight(true); p.setFlying(true); }
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 1f, 1f);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (p.isOnline() && flying.remove(id)) {
                        p.setFlying(false); p.setAllowFlight(false);
                        effect(p, PotionEffectType.SLOW_FALLING, 6, 1);
                    }
                }, 160L);
            }
        }
        return true;
    }

    /** Once per second: continuous passives. */
    void tick(Player p) {
        Element e = plugin.element(p);
        if (e == null || p.isDead()) return;
        var kb = p.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
        if (kb != null) kb.setBaseValue(e == Element.STONE ? 0.4 : 0);
        if (e == Element.TIDE) {
            effect(p, PotionEffectType.WATER_BREATHING, 3, 1);
            effect(p, PotionEffectType.DOLPHINS_GRACE, 3, 1);
            if (p.isSneaking() && p.isInWater()) heal(p, 0.25);
        }
        if (e == Element.VOLT && p.hasPotionEffect(PotionEffectType.SPEED)) effect(p, PotionEffectType.INVISIBILITY, 2, 1);
        if (e == Element.ARCANE) {
            int now = Math.min(60, plugin.elixir.getOrDefault(p.getUniqueId(), 60) + (p.isSneaking() ? 2 : 1));
            plugin.elixir.put(p.getUniqueId(), now);
            
        }
    }
}

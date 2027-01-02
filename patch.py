def rd(f): return open('src/main/java/me/brawl/'+f).read()
def wr(f,s): open('src/main/java/me/brawl/'+f,'w').write(s)
def sub(f,a,b):
    s=rd(f); assert a in s,(f,a); wr(f,s.replace(a,b,1))
def between(f,a,b,new):
    s=rd(f); i=s.index(a); j=s.index(b,i); wr(f,s[:i]+new+s[j:])
B='BrawlPlugin.java'
sub(B,'Scythes scythes;','Scythes scythes;\n    Gui gui;\n    Arsenal arsenal;')
sub(B,'book = new Book(this);','''gui = new Gui(this);
        arsenal = new Arsenal(this);
        getServer().getPluginManager().registerEvents(arsenal, this);
        getCommand("menu").setExecutor(gui);
        book = new Book(this);''')
sub(B,'weapons.shutdown(); ','weapons.shutdown(); arsenal.shutdown(); ')
sub(B,'        powers.cleanup(p);\n','        powers.cleanup(p);\n        traits.purge(p); // nothing from the old element may linger\n')
sub(B,'case "hud" -> progress.toggleHud(p);','''case "hud" -> progress.toggleHud(p);
            case "menu" -> gui.main(p);
            case "pick" -> { if (args.length >= 2) weapons.choose(p, args[1], args.length > 2); }''')
W='Weapons.java'
between(W,'    void openChoice(Player p, boolean second) {','    @EventHandler public void pick(','''    void openChoice(Player p, boolean second) { plugin.gui.weapons(p, second); }

    /** Run by the buttons of the weapon menu. */
    void choose(Player p, String name, boolean second) {
        Weapon w = Arrays.stream(Weapon.values()).filter(x -> x.name().equalsIgnoreCase(name)).findFirst().orElse(null);
        if (w == null || plugin.settings.get("w." + w.name() + ".enabled") == 0) return;
        if (second) {
            if (w == weapon(p) || !p.getInventory().contains(Material.DRAGON_EGG) || (second(p) != null && !p.isOp())) return;
        } else if (weapon(p) != null && !p.isOp()) {
            p.sendMessage("You already have a weapon. A Crystal of Elements lets you pick again.");
            return;
        }
        plugin.traits.purge(p);
        p.getPersistentDataContainer().set(second ? secondKey : chosen, PersistentDataType.STRING, w.name());
        if (!second) charge.remove(p.getUniqueId());
        p.sendMessage(Component.text((second ? "Second passive: " : "Weapon trait: ") + w.title, NamedTextColor.GOLD));
    }

''')
sub(W,'case CROSSBOW, BOW, TRIDENT, COBWEB, WINDCHARGE -> m == w.icon;','case CROSSBOW, BOW, TRIDENT, WINDCHARGE -> m == w.icon;\n            case COBWEB -> m.name().endsWith("_SWORD");')
sub(W,'    private void strike(Player p, LivingEntity t, Weapon w, double hearts) {','    void strike(Player p, LivingEntity t, Weapon w, double hearts) {')
sub(W,'case BOW -> hexed.put(p.getUniqueId(), System.currentTimeMillis() + 10_000);','case BOW -> plugin.arsenal.beams(p);')
sub(W,'case TRIDENT -> wave(p);','case TRIDENT -> plugin.arsenal.storm(p);')
sub(W,'case SWORD -> dance.put(p.getUniqueId(), System.currentTimeMillis() + 8000);','case SWORD -> { dance.put(p.getUniqueId(), System.currentTimeMillis() + 8000); plugin.arsenal.dualWield(p); }')
sub(W,'(1 + 0.25 * plugin.settings.get("w.SWORD.active") / 100.0)','(1 + 0.5 * plugin.settings.get("w.SWORD.active") / 100.0)')
# the trident stuns more often, and every hit strikes during a thunderstorm
s=rd(W); i=s.index('                if (ThreadLocalRandom.current().nextDouble() < 0.05) {'); j=s.index('            case SWORD -> {',i)
wr(W,s[:i]+'''                boolean stun = ThreadLocalRandom.current().nextDouble() < 0.2;
                boolean storm = plugin.arsenal.storming(p);
                if (stun || storm) {
                    t.getWorld().strikeLightningEffect(t.getLocation());
                    if (storm) Bukkit.getScheduler().runTask(plugin, () -> { if (!t.isDead()) strike(p, t, Weapon.TRIDENT, 1); });
                    if (stun) plugin.mythics.stun(t, 1500);
                }
            }
'''+s[j:])
# wind charges behave normally again, with a stronger boost
between(W,'    // ---- wind charge double jump ----','    // ---- spears are banned ----','''    // ---- wind charges: 1.5x launch, and hits with them charge the active ----

    @EventHandler public void windLand(ProjectileHitEvent ev) {
        if (!(ev.getEntity() instanceof AbstractWindCharge charge) || !(charge.getShooter() instanceof Player p)
                || weapon(p) != Weapon.WINDCHARGE) return;
        if (ev.getHitEntity() instanceof LivingEntity && Powers.enemy(p, ev.getHitEntity())) gain(p, Weapon.WINDCHARGE);
        Location at = charge.getLocation();
        if (!p.getWorld().equals(at.getWorld()) || p.getLocation().distanceSquared(at) > 9) return;
        Vector away = p.getLocation().toVector().subtract(at.toVector()).setY(0);
        if (away.lengthSquared() > 0.01) away.normalize().multiply(0.6);
        // next tick, after the vanilla burst, so the stronger launch is the one that counts
        Bukkit.getScheduler().runTask(plugin, () -> p.setVelocity(new Vector(away.getX(), 1.35, away.getZ())));
    }

''')
s=rd(W); i=s.index('        boolean wind = w == Weapon.WINDCHARGE && survival;'); j=s.index('    void shutdown() {',i)
wr(W,s[:i]+'    }\n\n'+s[j:])
E='Weapon.java'
import re
s=rd(E)
def desc(name,passive,active):
    global s
    s,n=re.subn(r'('+name+r'\("[^"]*", Material\.\w+, \d+, )"[^"]*", "[^"]*"\)',lambda m:m.group(1)+'"%s", "%s")'%(passive,active),s); assert n==1,name
desc('BOW','After 4 full shots, arrows pierce and home until you are hit.','Beam Volley: three powerful beams.')
desc('TRIDENT','Sword speed, disables shields, stuns 20% of hits. In a thunderstorm every hit strikes.','Storm Call: a real thunderstorm for 20s.')
desc('WINDCHARGE','Your wind charges launch you 1.5x as hard. Hit enemies with them to charge.','Cyclone Core: a giant wind charge.')
desc('COBWEB','Permanent Weaving. Every 10th sword hit webs your target.','Spider\'s Snare: web every enemy around you.')
desc('SWORD','Every 3rd hit in a row is followed by three critical hits.','Dual Wield: two swords and 1.5x damage for 8s, shield set aside.')
wr(E,s)
# one sweep removes every temporary attribute the plugin ever added
T='Traits.java'
between(T,'    private void cleanse(Player p) {','    @EventHandler public void death(PlayerDeathEvent ev) { cleanse','''    /** Modifiers that belong to items; removing them would break the item while held. */
    private static final Set<String> ITEM_KEYS = Set.of("hammer_speed", "scythe_damage", "scythe_speed");

    void purge(Player p) { cleanse(p); }

    private void cleanse(Player p) {
        bloodArmed.remove(p.getUniqueId());
        timed.keySet().removeIf(k -> k.startsWith(p.getUniqueId().toString()));
        for (Attribute type : Registry.ATTRIBUTE) {
            var a = p.getAttribute(type);
            if (a == null) continue;
            for (AttributeModifier m : new ArrayList<>(a.getModifiers()))
                if (m.getKey().getNamespace().equals("elementbrawl") && !ITEM_KEYS.contains(m.getKey().getKey()))
                    a.removeModifier(m);
        }
        var knock = p.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
        if (knock != null) knock.setBaseValue(0);
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        if (max != null && !p.isDead() && p.getHealth() > max.getValue()) p.setHealth(max.getValue());
    }

''')
p='src/main/resources/plugin.yml'; y=open(p).read().replace("version: '20.0'","version: '21.0'").rstrip()+"\n  menu:\n    usage: '/menu'\n"; open(p,'w').write(y)
open('README.md','a').write('\n## Version 21\n/menu opens the button menu. Bow beams, trident storm, dual wield, wind charge boost.\n')

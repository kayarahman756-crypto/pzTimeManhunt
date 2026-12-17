
package com.pzteam.pztimemanhunt;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.*;

public final class PzTimeManhunt extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private final Set<UUID> empowered = new HashSet<>();
    private final Map<UUID, Long> cooldownUntil = new HashMap<>();
    private final Map<UUID, Long> lockedUntil = new HashMap<>();
    private final Map<UUID, Long> revealUntil = new HashMap<>();
    private final Map<UUID, Integer> uses = new HashMap<>();
    private final Map<UUID, Deque<Location>> history = new HashMap<>();
    private final Map<UUID, Float> oldWalkSpeed = new HashMap<>();
    private final Map<UUID, Boolean> oldAi = new HashMap<>();
    private final Set<UUID> frozenPlayers = new HashSet<>();
    private final Map<UUID, Location> frozenLocations = new HashMap<>();

    private UUID freezeOwner;
    private long freezeEnds;

    private static final String FX_CHANNEL = "pztimemanhunt:fx";

    @Override
    public void onEnable() {
        Objects.requireNonNull(getCommand("time")).setExecutor(this);
        Objects.requireNonNull(getCommand("time")).setTabCompleter(this);
        Objects.requireNonNull(getCommand("pztime")).setExecutor(this);
        Objects.requireNonNull(getCommand("pztime")).setTabCompleter(this);

        getServer().getMessenger().registerOutgoingPluginChannel(this, FX_CHANNEL);
        getServer().getPluginManager().registerEvents(this, this);

        new BukkitRunnable() {
            @Override
            public void run() {
                tickHistory();
                tickFreeze();
                tickHud();
            }
        }.runTaskTimer(this, 1L, 1L);

        getLogger().info("pzTimeManhunt enabled.");
    }

    @Override
    public void onDisable() {
        unfreeze();
        getServer().getMessenger().unregisterOutgoingPluginChannel(this, FX_CHANNEL);
    }

    private void tickHistory() {
        for (UUID id : empowered) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !p.isOnline()) continue;

            Deque<Location> q = history.computeIfAbsent(id, k -> new ArrayDeque<>());
            q.addLast(p.getLocation().clone());

            while (q.size() > 100) q.removeFirst();
        }
    }

    private void tickFreeze() {
        if (freezeOwner == null) return;

        if (System.currentTimeMillis() >= freezeEnds) {
            unfreeze();
            return;
        }

        for (var entry : frozenLocations.entrySet()) {
            Entity entity = Bukkit.getEntity(entry.getKey());

            if (entity != null && entity.isValid()) {
                entity.teleport(entry.getValue());
                entity.setVelocity(new Vector(0, 0, 0));
            }
        }
    }

    private void tickHud() {
        long now = System.currentTimeMillis();

        for (UUID id : empowered) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;

            long left = Math.max(0, cooldownUntil.getOrDefault(id, 0L) - now);
            int count = uses.getOrDefault(id, 0);

            p.sendActionBar(net.kyori.adventure.text.Component.text(
                "Kalan Süre: %02d:%02d | Cezaya kalan kullanım: %d/5"
                    .formatted(left / 60000, (left / 1000) % 60, count)
            ));
        }

        for (var e : revealUntil.entrySet()) {
            if (e.getValue() > now) {
                Player runner = Bukkit.getPlayer(e.getKey());
                if (runner == null) continue;

                String coords = "§c[ pzTime ] " + runner.getName()
                    + " koordinat: "
                    + runner.getLocation().getBlockX() + ", "
                    + runner.getLocation().getBlockY() + ", "
                    + runner.getLocation().getBlockZ();

                for (Player hunter : Bukkit.getOnlinePlayers()) {
                    if (!empowered.contains(hunter.getUniqueId())) {
                        hunter.sendActionBar(coords);
                    }
                }
            }
        }

        revealUntil.entrySet().removeIf(e -> e.getValue() <= now);
    }

    private boolean admin(CommandSender s) {
        if (s.hasPermission("pztimemanhunt.admin")) return true;
        s.sendMessage("§cBu komut için OP olmalısın.");
        return false;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] a) {

        if (command.getName().equalsIgnoreCase("time")) {
            if (!admin(sender)) return true;

            if (a.length == 1 && a[0].equalsIgnoreCase("list")) {
                sender.sendMessage("§6Yetenekli oyuncular: §f"
                    + empowered.stream()
                    .map(id -> Optional.ofNullable(Bukkit.getPlayer(id))
                    .map(Player::getName).orElse(id.toString()))
                    .toList());
                return true;
            }

            if (a.length == 1 && a[0].equalsIgnoreCase("reload")) {
                reloadConfig();
                sender.sendMessage("§apzTimeManhunt yenilendi.");
                return true;
            }

            if (a.length == 2 && a[0].equalsIgnoreCase("remove")) {
                Player p = Bukkit.getPlayerExact(a[1]);

                if (p == null) {
                    sender.sendMessage("§cOyuncu çevrimiçi değil.");
                    return true;
                }

                empowered.remove(p.getUniqueId());
                history.remove(p.getUniqueId());
                uses.remove(p.getUniqueId());

                sender.sendMessage("§e" + p.getName() + " yetenekleri kaldırıldı.");
                return true;
            }

            if (a.length == 1) {
                Player p = Bukkit.getPlayerExact(a[0]);

                if (p == null) {
                    sender.sendMessage("§cOyuncu çevrimiçi değil.");
                    return true;
                }

                empowered.add(p.getUniqueId());
                uses.putIfAbsent(p.getUniqueId(), 0);

                sender.sendMessage("§a" + p.getName() + " artık pzTimeManhunt yeteneklerine sahip.");
                p.sendMessage("§aB: Zamanı dondur | V: 5 saniye geri sar");
                return true;
            }

            sender.sendMessage("§e/time <oyuncu> | /time remove <oyuncu> | /time list | /time reload");
            return true;
        }

        if (command.getName().equalsIgnoreCase("pztime")) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Oyuncu komutu gerekli.");
                return true;
            }

            if (a.length != 2 || !a[0].equalsIgnoreCase("use")) return true;

            if (!empowered.contains(p.getUniqueId())) {
                p.sendMessage("§cBu yetenek sende yok.");
                return true;
            }

            if (System.currentTimeMillis() < lockedUntil.getOrDefault(p.getUniqueId(), 0L)) {
                p.sendMessage("§cCezan nedeniyle yeteneklerin kilitli.");
                return true;
            }

            if (System.currentTimeMillis() < cooldownUntil.getOrDefault(p.getUniqueId(), 0L)) {
                p.sendMessage("§cYetenekler henüz hazır değil.");
                return true;
            }

            if (a[1].equalsIgnoreCase("freeze")) {
                if (freeze(p)) {
                    cooldownUntil.put(p.getUniqueId(), System.currentTimeMillis() + 30000L);
                    countUse(p);
                }
            } else if (a[1].equalsIgnoreCase("rewind")) {
                if (rewind(p)) {
                    cooldownUntil.put(p.getUniqueId(), System.currentTimeMillis() + 30000L);
                    countUse(p);
                }
            }

            return true;
        }

        return false;
    }

    private boolean freeze(Player owner) {
        if (freezeOwner != null) {
            owner.sendMessage("§cZaman zaten donmuş.");
            return false;
        }

        freezeOwner = owner.getUniqueId();
        freezeEnds = System.currentTimeMillis() + 5000L;

        sendEffect(owner, 1);

        for (World w : Bukkit.getWorlds()) {
            for (LivingEntity e : w.getLivingEntities()) {
                if (e.getUniqueId().equals(owner.getUniqueId())) continue;

                frozenLocations.put(e.getUniqueId(), e.getLocation().clone());

                if (e instanceof Player pl) {
                    oldWalkSpeed.put(pl.getUniqueId(), pl.getWalkSpeed());
                    pl.setWalkSpeed(0f);
                    frozenPlayers.add(pl.getUniqueId());
                } else if (e instanceof Mob mob) {
                    oldAi.put(mob.getUniqueId(), mob.hasAI());
                    mob.setAI(false);
                }

                e.setVelocity(new Vector(0, 0, 0));
            }
        }

        owner.sendMessage("§bZaman 5 saniyeliğine durduruldu!");
        return true;
    }

    private void unfreeze() {
        if (freezeOwner != null) {
            Player owner = Bukkit.getPlayer(freezeOwner);
            if (owner != null) sendEffect(owner, 2);
        }

        for (UUID id : frozenPlayers) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                p.setWalkSpeed(oldWalkSpeed.getOrDefault(id, 0.2f));
            }
        }

        for (World w : Bukkit.getWorlds()) {
            for (LivingEntity e : w.getLivingEntities()) {
                if (oldAi.containsKey(e.getUniqueId()) && e instanceof Mob mob) {
                    mob.setAI(oldAi.get(e.getUniqueId()));
                }
            }
        }

        frozenPlayers.clear();
        frozenLocations.clear();
        oldWalkSpeed.clear();
        oldAi.clear();
        freezeOwner = null;
        freezeEnds = 0;
    }

    private boolean rewind(Player p) {
        Deque<Location> q = history.get(p.getUniqueId());

        if (q == null || q.size() < 100) {
            p.sendMessage("§cGeri sarma için henüz 5 saniyelik konum geçmişin yok.");
            return false;
        }

        Location target = q.peekFirst();

        if (target == null || target.getWorld() == null) return false;

        Location from = p.getLocation().clone();
        teleportParticles(from);

        p.teleport(target);
        p.setFallDistance(0);

        teleportParticles(p.getLocation());
        p.sendMessage("§d5 saniye geri sarıldın!");

        return true;
    }

    private void countUse(Player p) {
        UUID id = p.getUniqueId();
        int n = uses.getOrDefault(id, 0) + 1;

        if (n >= 5) {
            uses.put(id, 0);
            applyRandomPenalty(p);
        } else {
            uses.put(id, n);
        }
    }

    private void applyRandomPenalty(Player p) {
        int choice = new Random().nextInt(5);

        switch (choice) {
            case 0 -> {
                p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 200, 0));
                sendEffect(p, 10);
            }
            case 1 -> {
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 300, 1));
                sendEffect(p, 11);
            }
            case 2 -> {
                p.setMetadata("pztm_nojump",
                    new org.bukkit.metadata.FixedMetadataValue(this,
                    System.currentTimeMillis() + 10000L));
                sendEffect(p, 12);
            }
            case 3 -> {
                revealUntil.put(p.getUniqueId(), System.currentTimeMillis() + 5000L);
                sendEffect(p, 13);
            }
            case 4 -> {
                lockedUntil.put(p.getUniqueId(), System.currentTimeMillis() + 60000L);
                sendEffect(p, 14);
            }
        }
    }

    private void teleportParticles(Location location) {
        if (location.getWorld() == null) return;

        location.getWorld().spawnParticle(
            Particle.PORTAL, location.clone().add(0, 0.9, 0),
            90, 0.45, 0.8, 0.45, 0.15
        );

        location.getWorld().spawnParticle(
            Particle.REVERSE_PORTAL, location.clone().add(0, 0.9, 0),
            24, 0.35, 0.65, 0.35, 0.05
        );
    }

    private void sendEffect(Player player, int code) {
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(code);
            player.sendPluginMessage(this, FX_CHANNEL, bytes.toByteArray());
        } catch (IOException ignored) {
            getLogger().warning("Efekt paketi gönderilemedi: " + player.getName());
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        Player p = e.getPlayer();

        if (p.hasMetadata("pztm_nojump")
            && e.getTo() != null
            && e.getTo().getY() > e.getFrom().getY() + 0.08) {

            long until = p.getMetadata("pztm_nojump").get(0).asLong();

            if (System.currentTimeMillis() < until) {
                Location to = e.getTo().clone();
                to.setY(e.getFrom().getY());
                e.setTo(to);
            } else {
                p.removeMetadata("pztm_nojump", this);
            }
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p
            && frozenPlayers.contains(p.getUniqueId())
            && e.getCause() == EntityDamageEvent.DamageCause.FALL) {
            e.setCancelled(true);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String a, String[] args) {
        if (c.getName().equalsIgnoreCase("time") && args.length == 1) {
            return List.of("remove", "list", "reload");
        }

        if (c.getName().equalsIgnoreCase("pztime") && args.length == 2) {
            return List.of("freeze", "rewind");
        }

        return Collections.emptyList();
    }
}


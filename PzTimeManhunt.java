
package com.pzteam.pztimemanhunt;

import org.bukkit.*;
import org.bukkit.command.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.metadata.FixedMetadataValue;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.*;

public final class PzTimeManhunt extends JavaPlugin
        implements Listener, CommandExecutor, TabCompleter {

    private static final String FX_CHANNEL = "pztimemanhunt:fx";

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

    private void sendEffect(Player player, int code) {
        if (player == null || !player.isOnline()) return;

        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeByte(code);
            player.sendPluginMessage(this, FX_CHANNEL, bytes.toByteArray());
        } catch (IOException exception) {
            getLogger().warning("Effect message could not be sent: " + exception.getMessage());
        }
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

        for (var entry : revealUntil.entrySet()) {
            if (entry.getValue() <= now) continue;

            Player runner = Bukkit.getPlayer(entry.getKey());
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

        revealUntil.entrySet().removeIf(e -> e.getValue() <= now);
    }

    private boolean admin(CommandSender sender) {
        if (sender.hasPermission("pztimemanhunt.admin")) return true;

        sender.sendMessage("§cBu komut için OP olmalısın.");
        return false;
    }

    @Override
    public boolean onCommand(
            CommandSender sender,
            Command command,
            String label,
            String[] args
    ) {
        if (command.getName().equalsIgnoreCase("time")) {
            if (!admin(sender)) return true;

            if (args.length == 1 && args[0].equalsIgnoreCase("list")) {
                sender.sendMessage("§6Yetenekli oyuncular: §f"
                        + empowered.stream()
                        .map(id -> Optional.ofNullable(Bukkit.getPlayer(id))
                                .map(Player::getName)
                                .orElse(id.toString()))
                        .toList());
                return true;
            }

            if (args.length == 1 && args[0].equalsIgnoreCase("reload")) {
                reloadConfig();
                sender.sendMessage("§apzTimeManhunt yenilendi.");
                return true;
            }

            if (args.length == 2 && args[0].equalsIgnoreCase("remove")) {
                Player p = Bukkit.getPlayerExact(args[1]);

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

            if (args.length == 1) {
                Player p = Bukkit.getPlayerExact(args[0]);

                if (p == null) {
                    sender.sendMessage("§cOyuncu çevrimiçi değil.");
                    return true;
                }

                empowered.add(p.getUniqueId());
                uses.putIfAbsent(p.getUniqueId(), 0);

                sender.sendMessage("§a" + p.getName()
                        + " artık pzTimeManhunt yeteneklerine sahip.");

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

            if (args.length != 2 || !args[0].equalsIgnoreCase("use")) {
                return true;
            }

            UUID id = p.getUniqueId();

            if (!empowered.contains(id)) {
                p.sendMessage("§cBu yetenek sende yok.");
                return true;
            }

            if (System.currentTimeMillis() < lockedUntil.getOrDefault(id, 0L)) {
                p.sendMessage("§cCezan nedeniyle yeteneklerin kilitli.");
                return true;
            }

            if (System.currentTimeMillis() < cooldownUntil.getOrDefault(id, 0L)) {
                p.sendMessage("§cYetenekler henüz hazır değil.");
                return true;
            }

            boolean success;

            if (args[1].equalsIgnoreCase("freeze")) {
                success = freeze(p);
            } else if (args[1].equalsIgnoreCase("rewind")) {
                success = rewind(p);
            } else {
                return true;
            }

            if (!success) return true;

            cooldownUntil.put(id, System.currentTimeMillis() + 30_000L);
            countUse(p);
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
        freezeEnds = System.currentTimeMillis() + 5_000L;

        for (World world : Bukkit.getWorlds()) {
            for (LivingEntity entity : world.getLivingEntities()) {
                if (entity.getUniqueId().equals(owner.getUniqueId())) continue;

                frozenLocations.put(entity.getUniqueId(), entity.getLocation().clone());

                if (entity instanceof Player player) {
                    oldWalkSpeed.put(player.getUniqueId(), player.getWalkSpeed());
                    player.setWalkSpeed(0f);
                    frozenPlayers.add(player.getUniqueId());
                } else if (entity instanceof Mob mob) {
                    oldAi.put(mob.getUniqueId(), mob.hasAI());
                    mob.setAI(false);
                }

                entity.setVelocity(new Vector(0, 0, 0));
            }
        }

        sendEffect(owner, 1);
        owner.sendMessage("§bZaman 5 saniyeliğine durduruldu!");
        return true;
    }

    private void unfreeze() {
        Player owner = freezeOwner == null ? null : Bukkit.getPlayer(freezeOwner);

        if (owner != null) {
            sendEffect(owner, 2);
        }

        for (UUID id : frozenPlayers) {
            Player player = Bukkit.getPlayer(id);

            if (player != null) {
                player.setWalkSpeed(oldWalkSpeed.getOrDefault(id, 0.2f));
            }
        }

        for (World world : Bukkit.getWorlds()) {
            for (LivingEntity entity : world.getLivingEntities()) {
                if (oldAi.containsKey(entity.getUniqueId()) && entity instanceof Mob mob) {
                    mob.setAI(oldAi.get(entity.getUniqueId()));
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

    private void teleportParticles(Location location) {
        World world = location.getWorld();
        if (world == null) return;

        world.spawnParticle(Particle.PORTAL, location.clone().add(0, 1, 0),
                90, 0.45, 0.8, 0.45, 0.15);

        world.spawnParticle(Particle.DRAGON_BREATH, location.clone().add(0, 1, 0),
                35, 0.35, 0.7, 0.35, 0.02);
    }

    private boolean rewind(Player player) {
        Deque<Location> q = history.get(player.getUniqueId());

        if (q == null || q.size() < 100) {
            player.sendMessage("§cGeri sarma için henüz 5 saniyelik konum geçmişin yok.");
            return false;
        }

        Location target = q.peekFirst();

        if (target == null || target.getWorld() == null) return false;

        teleportParticles(player.getLocation());
        player.teleport(target);
        player.setFallDistance(0);
        teleportParticles(target);

        player.sendMessage("§d5 saniye geri sarıldın!");
        return true;
    }

    private void countUse(Player player) {
        UUID id = player.getUniqueId();
        int count = uses.getOrDefault(id, 0) + 1;

        if (count >= 5) {
            uses.put(id, 0);
            applyRandomPenalty(player);
        } else {
            uses.put(id, count);
        }
    }

    private void applyRandomPenalty(Player player) {
        int choice = new Random().nextInt(5);

        switch (choice) {
            case 0 -> {
                player.addPotionEffect(new PotionEffect(
                        PotionEffectType.BLINDNESS, 200, 0));
                sendEffect(player, 10);
            }
            case 1 -> {
                player.addPotionEffect(new PotionEffect(
                        PotionEffectType.SLOWNESS, 300, 1));
                sendEffect(player, 11);
            }
            case 2 -> {
                player.setMetadata("pztm_nojump",
                        new FixedMetadataValue(this,
                                System.currentTimeMillis() + 10_000L));
                sendEffect(player, 12);
            }
            case 3 -> {
                revealUntil.put(player.getUniqueId(),
                        System.currentTimeMillis() + 5_000L);
                sendEffect(player, 13);
            }
            case 4 -> {
                lockedUntil.put(player.getUniqueId(),
                        System.currentTimeMillis() + 60_000L);
                sendEffect(player, 14);
            }
        }
    }

    @EventHandler
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();

        if (player.hasMetadata("pztm_nojump")
                && event.getTo() != null
                && event.getTo().getY() > event.getFrom().getY() + 0.08) {

            long until = player.getMetadata("pztm_nojump").get(0).asLong();

            if (System.currentTimeMillis() < until) {
                Location to = event.getTo().clone();
                to.setY(event.getFrom().getY());
                event.setTo(to);
            } else {
                player.removeMetadata("pztm_nojump", this);
            }
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player player
                && frozenPlayers.contains(player.getUniqueId())
                && event.getCause() == EntityDamageEvent.DamageCause.FALL) {
            event.setCancelled(true);
        }
    }

    @Override
    public List<String> onTabComplete(
            CommandSender sender,
            Command command,
            String alias,
            String[] args
    ) {
        if (command.getName().equalsIgnoreCase("time") && args.length == 1) {
            return List.of("remove", "list", "reload");
        }

        if (command.getName().equalsIgnoreCase("pztime") && args.length == 2) {
            return List.of("freeze", "rewind");
        }

        return Collections.emptyList();
    }
}


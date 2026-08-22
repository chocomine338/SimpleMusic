package com.qelmy.simplemusic;

import de.maxhenkel.voicechat.api.VoicechatAPI;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.audio.channels.LocationalAudioChannel;
import de.maxhenkel.voicechat.api.audio.players.AudioPlayer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Jukebox;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.BufferedInputStream;
import java.net.URL;
import java.util.HashMap;
import java.util.List;
import java.util.UUID;

public class SimpleMusic extends JavaPlugin implements CommandExecutor, Listener {

    private VoicechatServerApi voicechatApi;
    private NamespacedKey musicKey;
    private final HashMap<UUID, AudioPlayer> activePlayers = new HashMap<>();

    @Override
    public void onEnable() {
        this.musicKey = new NamespacedKey(this, "soundcloud_url");
        this.getCommand("music").setExecutor(this);
        getServer().getPluginManager().registerEvents(this, this);

        Bukkit.getScheduler().runTaskLater(this, () -> {
            try {
                this.voicechatApi = (VoicechatServerApi) Bukkit.getServicesManager().load(VoicechatAPI.class);
                getLogger().info("Simple Music успешно подключен к Simple Voice Chat API!");
            } catch (Exception e) {
                getLogger().severe("Simple Voice Chat не найден! Плагин отключен.");
                getServer().getPluginManager().disablePlugin(this);
            }
        }, 20L);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Команда только для игроков!");
            return true;
        }

        if (args.length >= 2 && args[0].equalsIgnoreCase("set")) {
            ItemStack item = player.getInventory().getItemInMainHand();
            
            if (item.getType() == Material.AIR || !item.getType().name().contains("MUSIC_DISC")) {
                player.sendMessage("§c[Simple Music] Вы должны держать в руке пластинку!");
                return true;
            }

            String url = args[1];
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.getPersistentDataContainer().set(musicKey, PersistentDataType.STRING, url);
                meta.setDisplayName("§b§lSimple Music Диск");
                meta.setLore(List.of("§7Ссылка: §e" + url, "§7Вставьте в проигрыватель для включения"));
                item.setItemMeta(meta);
                player.sendMessage("§a[Simple Music] Ссылка успешно привязана к пластинке!");
            }
            return true;
        }
        return false;
    }

    @EventHandler
    public void onJukeboxInteract(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_BLOCK || event.getClickedBlock() == null) return;
        if (event.getClickedBlock().getType() != Material.JUKEBOX) return;

        Jukebox jukebox = (Jukebox) event.getClickedBlock().getState();
        UUID jukeboxId = UUID.nameUUIDFromBytes((event.getClickedBlock().getLocation().hashCode() + "_" + event.getClickedBlock().getLocation().getBlockY()).getBytes());

        if (jukebox.isPlaying()) {
            if (activePlayers.containsKey(jukeboxId)) {
                activePlayers.get(jukeboxId).stopPlaying();
                activePlayers.remove(jukeboxId);
                return;
            }
        }

        ItemStack item = event.getItem();
        if (item == null || !item.hasItemMeta()) return;

        ItemMeta meta = item.getItemMeta();
        if (meta.getPersistentDataContainer().has(musicKey, PersistentDataType.STRING)) {
            String url = meta.getPersistentDataContainer().get(musicKey, PersistentDataType.STRING);
            
            event.setCancelled(true); 
            jukebox.setRecord(item.clone());
            jukebox.update();

            if (voicechatApi != null) {
                playAudioFromUrl(url, jukebox, jukeboxId);
            }
        }
    }

    private void playAudioFromUrl(String url, Jukebox jukebox, UUID jukeboxKey) {
        Bukkit.getScheduler().runTaskAsynchronously(this, () -> {
            try {
                BufferedInputStream stream = new BufferedInputStream(new URL(url).openStream());
                
                LocationalAudioChannel channel = voicechatApi.createLocationalAudioChannel(
                        UUID.randomUUID(),
                        voicechatApi.fromServerLevel(jukebox.getWorld()),
                        voicechatApi.createPosition(jukebox.getX() + 0.5, jukebox.getY() + 1, jukebox.getZ() + 0.5)
                );
                
                channel.setDistance(32.0f);
                
                byte[] buffer = new byte[960 * 2]; 
                short[] pcmBuffer = new short[960];
                
                AudioPlayer player = voicechatApi.createAudioPlayer(channel, voicechatApi.createEncoder(), pcmBuffer);
                activePlayers.put(jukeboxKey, player);
                player.startPlaying();

                int bytesRead;
                while ((bytesRead = stream.read(buffer)) != -1 && activePlayers.containsKey(jukeboxKey)) {
                    for (int i = 0; i < bytesRead / 2; i++) {
                        pcmBuffer[i] = (short) ((buffer[i * 2] & 0xff) | (buffer[i * 2 + 1] << 8));
                    }
                }
                stream.close();
                activePlayers.remove(jukeboxKey);

            } catch (Exception e) {
                getLogger().warning("Не удалось воспроизвести трек по ссылке: " + url);
            }
        });
    }
}

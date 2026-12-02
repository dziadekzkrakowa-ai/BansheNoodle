package pl.banshels.noodle;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

public final class BansheNoodle extends JavaPlugin {

    private DatapackInstaller installer;

    @Override
    public void onEnable() {
        installer = new DatapackInstaller(this);

        // Pierwsze uruchomienie: zapisz paczke swiata noodle w world/datapacks.
        if (!installer.isInstalled()) {
            String error = installer.install();
            if (error == null) {
                getLogger().warning("=====================================================");
                getLogger().warning("Zainstalowano paczke swiata noodle.");
                getLogger().warning("ZRESTARTUJ SERWER JESZCZE RAZ, zeby swiat sie zaladowal.");
                getLogger().warning("=====================================================");
            } else {
                getLogger().severe("Nie udalo sie zainstalowac paczki swiata noodle: " + error);
            }
        }

        PluginCommand command = getCommand("noodle");
        if (command != null) {
            NoodleCommand executor = new NoodleCommand(this, installer);
            command.setExecutor(executor);
            command.setTabCompleter(executor);
        }
        getLogger().info("BansheNoodle wlaczony.");
    }
}

/** Kolorowanie tekstu kodami &. */
final class Text {

    private static final LegacyComponentSerializer AMPERSAND = LegacyComponentSerializer.legacyAmpersand();

    private Text() {
    }

    static Component color(String text) {
        return AMPERSAND.deserialize(text);
    }
}

/** Zapisuje paczke danych (data pack) z wymiarem noodle do world/datapacks/banshe_noodle. */
final class DatapackInstaller {

    static final String PACK_FOLDER = "banshe_noodle";
    static final String WORLD_KEY = "noodle:noodle";

    private static final String DIMENSION_JSON = """
            {
              "type": "noodle:overworld",
              "generator": {
                "type": "minecraft:noise",
                "settings": "noodle:overworld",
                "biome_source": {
                  "type": "minecraft:multi_noise",
                  "preset": "minecraft:overworld"
                }
              }
            }
            """;

    private final BansheNoodle plugin;

    DatapackInstaller(BansheNoodle plugin) {
        this.plugin = plugin;
    }

    private File packDir() {
        World main = Bukkit.getWorlds().get(0);
        return new File(new File(main.getWorldFolder(), "datapacks"), PACK_FOLDER);
    }

    boolean isInstalled() {
        return new File(packDir(), "pack.mcmeta").isFile();
    }

    /** Zwraca null, gdy wszystko poszlo dobrze, albo tresc bledu. */
    String install() {
        try {
            // Typ wymiaru bierzemy z wlasnych danych serwera (zawsze zgodny z ta wersja gry),
            // zmieniamy tylko wysokosc swiata na taka jak w paczce noodle.
            JsonObject dimensionType = readVanillaJson("data/minecraft/dimension_type/overworld.json");
            if (dimensionType == null) {
                return "Nie moge odczytac danych wymiaru z serwera (dimension_type/overworld.json).";
            }
            dimensionType.addProperty("min_y", -64);
            dimensionType.addProperty("height", 512);
            dimensionType.addProperty("logical_height", 512);

            byte[] noiseSettings;
            try (InputStream in = plugin.getResource("noodle_noise_settings.json")) {
                if (in == null) {
                    return "Brak pliku noodle_noise_settings.json w pluginie.";
                }
                noiseSettings = in.readAllBytes();
            }

            // pack.mcmeta: formaty bierzemy z wbudowanej paczki serwera.
            JsonObject pack = new JsonObject();
            JsonObject vanillaMeta = readVanillaJson("pack.mcmeta");
            boolean copied = false;
            if (vanillaMeta != null && vanillaMeta.has("pack") && vanillaMeta.get("pack").isJsonObject()) {
                JsonObject vanillaPack = vanillaMeta.getAsJsonObject("pack");
                for (String key : new String[]{"pack_format", "min_format", "max_format", "supported_formats"}) {
                    if (vanillaPack.has(key)) {
                        pack.add(key, vanillaPack.get(key));
                        copied = true;
                    }
                }
            }
            if (!copied) {
                pack.addProperty("pack_format", 94);
            }
            pack.addProperty("description", "BansheLS - swiat noodle");
            JsonObject meta = new JsonObject();
            meta.add("pack", pack);

            Gson gson = new Gson();
            File root = packDir();
            write(new File(root, "data/noodle/dimension_type/overworld.json"), gson.toJson(dimensionType).getBytes(StandardCharsets.UTF_8));
            write(new File(root, "data/noodle/worldgen/noise_settings/overworld.json"), noiseSettings);
            write(new File(root, "data/noodle/dimension/noodle.json"), DIMENSION_JSON.getBytes(StandardCharsets.UTF_8));
            // pack.mcmeta na koncu - dopiero on oznacza, ze instalacja sie udala.
            write(new File(root, "pack.mcmeta"), gson.toJson(meta).getBytes(StandardCharsets.UTF_8));
            return null;
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Blad instalacji paczki noodle", e);
            return String.valueOf(e.getMessage());
        }
    }

    private JsonObject readVanillaJson(String path) throws IOException {
        try (InputStream in = Bukkit.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) {
                return null;
            }
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    private void write(File file, byte[] content) throws IOException {
        file.getParentFile().mkdirs();
        Files.write(file.toPath(), content);
    }
}

/** /noodle - teleport na swiat noodle. /noodle install - (OP) ponowny zapis paczki. */
final class NoodleCommand implements CommandExecutor, TabCompleter {

    private final BansheNoodle plugin;
    private final DatapackInstaller installer;

    NoodleCommand(BansheNoodle plugin, DatapackInstaller installer) {
        this.plugin = plugin;
        this.installer = installer;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length >= 1 && args[0].equalsIgnoreCase("install")) {
            if (!sender.hasPermission("banshels.noodle.admin")) {
                sender.sendMessage(Text.color("&cNie masz uprawnien do tej komendy."));
                return true;
            }
            String error = installer.install();
            if (error != null) {
                sender.sendMessage(Text.color("&cBlad instalacji: " + error));
            } else {
                sender.sendMessage(Text.color("&aPaczka swiata noodle zostala zapisana. &7Zrestartuj serwer, zeby swiat sie zaladowal."));
            }
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage(Text.color("&cTa komenda jest dostepna tylko dla graczy."));
            return true;
        }
        if (!player.hasPermission("banshels.noodle")) {
            player.sendMessage(Text.color("&cNie masz uprawnien do tej komendy."));
            return true;
        }

        World world = findWorld();
        if (world == null) {
            player.sendMessage(Text.color("&cSwiat noodle nie jest jeszcze zaladowany. Administrator musi zrestartowac serwer."));
            return true;
        }

        final int x = 0;
        final int z = 0;
        world.getChunkAtAsync(x >> 4, z >> 4).thenAccept(chunk ->
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (!player.isOnline()) {
                        return;
                    }
                    int y = world.getHighestBlockYAt(x, z);
                    Location target = new Location(world, x + 0.5, y + 1, z + 0.5);
                    player.teleportAsync(target).thenAccept(success -> {
                        if (success) {
                            player.sendMessage(Text.color("&aTeleportowano na swiat noodle!"));
                        }
                    });
                }));
        return true;
    }

    private World findWorld() {
        NamespacedKey key = NamespacedKey.fromString(DatapackInstaller.WORLD_KEY);
        if (key != null) {
            World byKey = Bukkit.getWorld(key);
            if (byKey != null) {
                return byKey;
            }
        }
        for (World world : Bukkit.getWorlds()) {
            if (world.getName().toLowerCase().contains("noodle")) {
                return world;
            }
        }
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> result = new ArrayList<>();
        if (args.length == 1 && sender.hasPermission("banshels.noodle.admin") && "install".startsWith(args[0].toLowerCase())) {
            result.add("install");
        }
        return result;
    }
}

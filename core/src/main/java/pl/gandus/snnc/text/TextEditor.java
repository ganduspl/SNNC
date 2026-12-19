package pl.gandus.snnc.text;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Vector3f;

public final class TextEditor {
    private static final String PERMISSION = "snnc.text.admin";
    private static final LegacyComponentSerializer COLORS = LegacyComponentSerializer.builder()
        .character('&').hexColors().build();
    private static final List<String> ACTIONS = List.of("create", "edit", "background", "billboard", "scale", "place", "list", "remove");
    private static final List<String> BACKGROUNDS = List.of("tlo", "bez");
    private static final List<String> BILLBOARDS = List.of("fixed", "vertical", "center");
    private final NamespacedKey key;
    public TextEditor(JavaPlugin plugin) { key = new NamespacedKey(plugin, "custom_text"); }

    private static void msg(CommandSender sender, String message) {
        sender.sendMessage("§b§lNapisy §8» §r" + message);
    }
    private static Player player(CommandSender sender) {
        if (sender instanceof Player p) return p;
        throw new IllegalArgumentException("Ta komenda wymaga gracza.");
    }
    private static void require(boolean valid, String usage) {
        if (!valid) throw new IllegalArgumentException("Użycie: /snnctext " + usage);
    }
    private static Component parse(String[] args, int start) {
        String raw = TextOptions.content(String.join(" ", Arrays.copyOfRange(args, start, args.length)));
        return COLORS.deserialize(raw);
    }
    private static Display.Billboard billboard(String input) {
        return Display.Billboard.valueOf(TextOptions.billboard(input));
    }
    private static void background(TextDisplay d, boolean enabled) {
        d.setDefaultBackground(false);
        d.setBackgroundColor(Color.fromARGB(enabled ? 0xA0000000 : 0x00000000));
    }
    private static Location target(Player p) {
        RayTraceResult hit = p.rayTraceBlocks(12, FluidCollisionMode.NEVER);
        if (hit == null || hit.getHitBlock() == null || hit.getHitBlockFace() == null)
            throw new IllegalArgumentException("Spójrz na blok w zasięgu 12 kratek.");
        Block b = hit.getHitBlock();
        BlockFace face = hit.getHitBlockFace();
        Vector normal = face.getDirection();
        Location pos = b.getLocation().add(.5, .5, .5).add(normal.clone().multiply(.56));
        boolean horizontal = face == BlockFace.UP || face == BlockFace.DOWN;
        if (horizontal) {
            normal = p.getEyeLocation().toVector().subtract(pos.toVector()).setY(0);
            if (normal.lengthSquared() < 0.0001) normal = new Vector(0,0,1);
        }
        pos.setDirection(normal);
        pos.setPitch(0f);
        return pos;
    }
    private boolean owned(TextDisplay d) {
        return d.isValid() && d.getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }
    private static String id(TextDisplay d) {
        return d.getUniqueId().toString().substring(0, 8);
    }
    private List<TextDisplay> loaded() {
        List<TextDisplay> out = new ArrayList<>();
        for (World w : Bukkit.getWorlds())
            for (TextDisplay d : w.getEntitiesByClass(TextDisplay.class))
                if (owned(d)) out.add(d);
        return out;
    }
    private TextDisplay find(String input) {
        if (!input.matches("(?i)[a-f0-9]{8}|[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}"))
            throw new IllegalArgumentException("Podaj ID napisu z /snnctext list.");
        List<TextDisplay> matches = loaded().stream().filter(d ->
            id(d).equalsIgnoreCase(input) || d.getUniqueId().toString().equalsIgnoreCase(input)).toList();
        if (matches.size() != 1)
            throw new IllegalArgumentException(matches.isEmpty() ? "Nie znaleziono napisu. Podejdź do niego, aby wczytać chunk." : "Powtarzające się ID. Użyj pełnego UUID z listy.");
        return matches.get(0);
    }
    public boolean command(CommandSender sender, String[] a) {
        if (!sender.hasPermission(PERMISSION)) { msg(sender, "§cNie masz uprawnień."); return true; }
        try {
            if (a.length == 0 || a[0].equalsIgnoreCase("help")) { help(sender); return true; }
            switch (a[0].toLowerCase(Locale.ROOT)) {
                case "create" -> {
                    require(a.length >= 4, "create <tlo|bez> <fixed|vertical|center> <tekst>");
                    boolean bg = TextOptions.background(a[1]);
                    Display.Billboard mode = billboard(a[2]);
                    Component text = parse(a, 3);
                    Location loc = target(player(sender));
                    TextDisplay d = loc.getWorld().spawn(loc, TextDisplay.class, entity -> {
                        entity.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
                        entity.setPersistent(true);
                        entity.text(text);
                        entity.setBillboard(mode);
                        entity.setAlignment(TextDisplay.TextAlignment.CENTER);
                        entity.setLineWidth(240);
                        entity.setShadowed(true);
                        entity.setSeeThrough(false);
                        entity.setBrightness(new Display.Brightness(15, 15));
                        background(entity, bg);
                    });
                    msg(sender, "§aUtworzono napis. §7ID: §b" + id(d));
                }
                case "list" -> {
                    require(a.length == 1, "list");
                    List<TextDisplay> displays = loaded();
                    if (sender instanceof Player p) {
                        Location here = p.getLocation();
                        displays.removeIf(d -> !d.getWorld().equals(p.getWorld()) || d.getLocation().distanceSquared(here) > 64*64);
                        displays.sort(Comparator.comparingDouble(d -> d.getLocation().distanceSquared(here)));
                    }
                    msg(sender, "§7Wczytane napisy" + (sender instanceof Player ? " w promieniu 64 bloków" : "") + ": §f" + displays.size());
                    for (TextDisplay d : displays.stream().limit(40).toList()) {
                        Location l = d.getLocation();
                        sender.sendMessage(COLORS.deserialize("&e" + id(d) + " &7(" + l.getBlockX() + ", " + l.getBlockY() + ", " + l.getBlockZ() + ") &f")
                            .append(d.text()).append(COLORS.deserialize(" &8[" + d.getUniqueId() + "]")));
                    }
                    if (displays.size() > 40) msg(sender, "§7Pokazano 40; podejdź bliżej wybranego napisu.");
                }
                case "edit" -> {
                    require(a.length >= 3, "edit <id> <tekst>");
                    find(a[1]).text(parse(a, 2));
                    msg(sender, "§aZmieniono tekst.");
                }
                case "background" -> {
                    require(a.length == 3, "background <id> <tlo|bez>");
                    background(find(a[1]), TextOptions.background(a[2]));
                    msg(sender, "§aZmieniono tło.");
                }
                case "billboard" -> {
                    require(a.length == 3, "billboard <id> <fixed|vertical|center>");
                    find(a[1]).setBillboard(billboard(a[2]));
                    msg(sender, "§aZmieniono obracanie tekstu.");
                }
                case "scale" -> {
                    require(a.length == 3, "scale <id> <0.1-5>");
                    float size = TextOptions.scale(a[2]);
                    TextDisplay d = find(a[1]);
                    Transformation tr = d.getTransformation();
                    d.setTransformation(new Transformation(tr.getTranslation(), tr.getLeftRotation(), new Vector3f(size), tr.getRightRotation()));
                    msg(sender, "§aRozmiar: §f" + size);
                }
                case "place" -> {
                    require(a.length == 2, "place <id>");
                    TextDisplay d = find(a[1]);
                    Location dest = target(player(sender));
                    if (!d.teleport(dest)) throw new IllegalArgumentException("Nie udało się przenieść napisu.");
                    msg(sender, "§aPrzeniesiono napis.");
                }
                case "remove" -> {
                    require(a.length == 2, "remove <id>");
                    find(a[1]).remove();
                    msg(sender, "§aUsunięto napis.");
                }
                default -> help(sender);
            }
        } catch (IllegalArgumentException ex) { msg(sender, "§c" + ex.getMessage()); }
        return true;
    }
    private static void help(CommandSender s) {
        msg(s, "§bEdytor napisów 3D");
        s.sendMessage("§7/snnctext create <tlo|bez> <fixed|vertical|center> <tekst>");
        s.sendMessage("§7/snnctext list | edit <id> <tekst> | remove <id>");
        s.sendMessage("§7/snnctext scale <id> <0.1-5> | place <id>");
        s.sendMessage("§7/snnctext background <id> <tlo|bez> | billboard <id> <tryb>");
        s.sendMessage("§7Kolory: &c&lTest, &#FFAA00Złoty, \\n nowa linia.");
    }
    public List<String> complete(CommandSender sender, String[] a) {
        if (!sender.hasPermission(PERMISSION) || a.length == 0) return List.of();
        List<String> options = List.of();
        String action = a[0].toLowerCase(Locale.ROOT);
        if (a.length == 1) options = ACTIONS;
        else if (action.equals("create") && a.length == 2) options = BACKGROUNDS;
        else if (action.equals("create") && a.length == 3) options = BILLBOARDS;
        else if (a.length == 2 && ACTIONS.contains(action) && !action.equals("list"))
            options = loaded().stream().map(TextEditor::id).distinct().sorted().limit(100).toList();
        else if (a.length == 3 && action.equals("background")) options = BACKGROUNDS;
        else if (a.length == 3 && action.equals("billboard")) options = BILLBOARDS;
        else if (a.length == 3 && action.equals("scale")) options = List.of("0.35", "0.5", "1", "2", "3");
        String prefix = a[a.length-1].toLowerCase(Locale.ROOT);
        return options.stream().filter(x -> x.startsWith(prefix)).toList();
    }
}

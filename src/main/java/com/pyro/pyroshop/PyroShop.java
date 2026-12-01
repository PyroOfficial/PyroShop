package com.pyro.pyroshop;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.title.Title;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.*;

public class PyroShop extends JavaPlugin implements Listener {

    private YamlConfiguration data;
    private File dataFile;

    private final Map<UUID, Integer> playtime = new HashMap<>();
    private final Map<Category, List<ShopItem>> shopItems =
            new EnumMap<>(Category.class);

    private NamespacedKey knockbackStickKey;

    private enum Category {
        WEAPONS("Weapons", Material.IRON_SWORD),
        TOOLS("Tools", Material.IRON_PICKAXE),
        ARMOUR("Armour", Material.IRON_CHESTPLATE),
        ENCHANTMENTS("Enchantments", Material.ENCHANTED_BOOK),
        SPECIAL("Special", Material.NETHER_STAR),
        BLOCKS("Blocks", Material.BRICKS),
        REDSTONE("Redstone", Material.REDSTONE),
        FOOD("Food", Material.COOKED_BEEF),
        RANGED("Ranged", Material.BOW),
        FARMING("Farming", Material.WHEAT);

        final String title;
        final Material icon;

        Category(String title, Material icon) {
            this.title = title;
            this.icon = icon;
        }
    }

    private record ShopItem(
            String name,
            Material material,
            int amount,
            int price,
            String enchantment,
            int enchantmentLevel,
            boolean bedrock
    ) {}

    private static class ShopHolder implements InventoryHolder {
        private Inventory inventory;
        private final Category category;
        private final Map<Integer, ShopItem> items = new HashMap<>();

        ShopHolder(Category category) {
            this.category = category;
        }

        @Override
        public Inventory getInventory() {
            return inventory;
        }
    }

    @Override
    public void onEnable() {
        knockbackStickKey = new NamespacedKey(this, "knockback_stick");

        loadData();
        createShopItems();

        Bukkit.getPluginManager().registerEvents(this, this);

        Objects.requireNonNull(getCommand("shop")).setExecutor(
                (sender, command, label, args) -> {
                    if (!(sender instanceof Player player)) {
                        sender.sendMessage("Players only.");
                        return true;
                    }

                    openMainMenu(player);
                    return true;
                }
        );

        Objects.requireNonNull(getCommand("pyroshop")).setExecutor(
                (sender, command, label, args) -> {

                    // Only Pyrooo_ can add or remove Shop Admins.
                    if (args.length == 2 &&
                            (args[1].equalsIgnoreCase("add") ||
                             args[1].equalsIgnoreCase("remove"))) {

                        // Only Pyrooo_ can manage Shop Admins in-game.
// The server console is also allowed.
if (sender instanceof Player player &&
        !player.getName().equalsIgnoreCase("Pyrooo_")) {
    sender.sendMessage("Only Pyrooo_ can manage Shop Admins.");
    return true;
}

String targetName = args[0];

// Use the actual UUID if the player is online.
Player onlineTarget = Bukkit.getPlayerExact(targetName);

UUID targetUUID = onlineTarget != null
        ? onlineTarget.getUniqueId()
        : Bukkit.getOfflinePlayer(targetName).getUniqueId();
                        List<String> admins = data.getStringList("shopAdmins");

                        if (args[1].equalsIgnoreCase("add")) {
                            if (admins.contains(targetUUID.toString())) {
                                sender.sendMessage("That player is already a Shop Admin.");
                                return true;
                            }

                            admins.add(targetUUID.toString());
                            data.set("shopAdmins", admins);
                            saveData();

                            sender.sendMessage("Added " + targetName + " as a Shop Admin.");

                            Player target = Bukkit.getPlayer(targetUUID);
                            if (target != null) {
                                target.sendMessage("You have been made a PyroShop Admin!");
                            }

                            return true;
                        }

                        if (args[1].equalsIgnoreCase("remove")) {
                            if (!admins.remove(targetUUID.toString())) {
                                sender.sendMessage("That player isn't a Shop Admin.");
                                return true;
                            }

                            data.set("shopAdmins", admins);
                            saveData();

                            sender.sendMessage("Removed " + targetName + " from Shop Admins.");

                            Player target = Bukkit.getPlayer(targetUUID);
                            if (target != null) {
                                target.sendMessage("Your PyroShop Admin access has been removed.");
                            }

                            return true;
                        }
                    }

                    // All other administrative commands require Shop Admin access.
                    if (!isShopAdmin(sender)) {
                        sender.sendMessage("You don't have PyroShop Admin permissions.");
                        return true;
                    }

                    if (args.length == 1 &&
                            args[0].equalsIgnoreCase("reload")) {

                        saveData();
                        data = YamlConfiguration.loadConfiguration(dataFile);

                        sender.sendMessage("PyroShop data reloaded successfully!");
                        return true;
                    }

                    if (args.length == 2 &&
                            args[0].equalsIgnoreCase("resetbedrock")) {

                        UUID uuid = Bukkit.getOfflinePlayer(args[1]).getUniqueId();

                        data.set("players." + uuid + ".bedrockPurchases", 0);
                        saveData();

                        sender.sendMessage("Reset bedrock purchases for " + args[1] + ".");
                        return true;
                    }

                    sender.sendMessage("PyroShop Commands:");
                    sender.sendMessage("/pyroshop reload");
                    sender.sendMessage("/pyroshop resetbedrock <player>");
                    sender.sendMessage("/pyroshop <username> add");
                    sender.sendMessage("/pyroshop <username> remove");

                    return true;
                }
        );

        startPlaytimeRewards();
        startDataSaving();

        getLogger().info("PyroShop enabled!");
    }

    @Override
    public void onDisable() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            savePlayerProgress(player);
        }
        saveData();
    }

    // ---------------- ITEM SETUP ----------------

    private void createShopItems() {
        for (Category category : Category.values()) {
            shopItems.put(category, new ArrayList<>());
        }

        // WEAPONS
        add(Category.WEAPONS, "Iron Sword", Material.IRON_SWORD, 1, 12);
        add(Category.WEAPONS, "Iron Axe", Material.IRON_AXE, 1, 10);
        add(Category.WEAPONS, "Bow", Material.BOW, 1, 10);
        add(Category.WEAPONS, "Crossbow", Material.CROSSBOW, 1, 14);
        add(Category.WEAPONS, "Mace", Material.MACE, 1, 130);
        add(Category.WEAPONS, "Trident", Material.TRIDENT, 1, 75);
        addIfAvailable(Category.WEAPONS, "Iron Spear", "IRON_SPEAR", 1, 60);

        // TOOLS
        add(Category.TOOLS, "Iron Pickaxe", Material.IRON_PICKAXE, 1, 12);
        add(Category.TOOLS, "Iron Shovel", Material.IRON_SHOVEL, 1, 7);
        add(Category.TOOLS, "Iron Hoe", Material.IRON_HOE, 1, 7);
        add(Category.TOOLS, "Shears", Material.SHEARS, 1, 3);
        add(Category.TOOLS, "Flint and Steel", Material.FLINT_AND_STEEL, 1, 3);
        add(Category.TOOLS, "Shield", Material.SHIELD, 1, 12);

        // ARMOUR
        add(Category.ARMOUR, "Iron Helmet", Material.IRON_HELMET, 1, 12);
        add(Category.ARMOUR, "Iron Chestplate", Material.IRON_CHESTPLATE, 1, 20);
        add(Category.ARMOUR, "Iron Leggings", Material.IRON_LEGGINGS, 1, 16);
        add(Category.ARMOUR, "Iron Boots", Material.IRON_BOOTS, 1, 10);
        add(Category.ARMOUR, "Chainmail Helmet", Material.CHAINMAIL_HELMET, 1, 9);
        add(Category.ARMOUR, "Chainmail Chestplate", Material.CHAINMAIL_CHESTPLATE, 1, 15);
        add(Category.ARMOUR, "Chainmail Leggings", Material.CHAINMAIL_LEGGINGS, 1, 12);
        add(Category.ARMOUR, "Chainmail Boots", Material.CHAINMAIL_BOOTS, 1, 8);

        // RANGED
        add(Category.RANGED, "Bow", Material.BOW, 1, 10);
        add(Category.RANGED, "Crossbow", Material.CROSSBOW, 1, 14);
        add(Category.RANGED, "Arrows x16", Material.ARROW, 16, 4);
        add(Category.RANGED, "Arrows x32", Material.ARROW, 32, 7);
        add(Category.RANGED, "Spectral Arrows x16", Material.SPECTRAL_ARROW, 16, 7);

        // ENCHANTMENTS - general, mace, spear and trident
        enchant("Sharpness I", "sharpness", 1, 8);
        enchant("Sharpness II", "sharpness", 2, 15);
        enchant("Protection I", "protection", 1, 8);
        enchant("Protection II", "protection", 2, 15);
        enchant("Efficiency I", "efficiency", 1, 7);
        enchant("Efficiency II", "efficiency", 2, 13);
        enchant("Unbreaking I", "unbreaking", 1, 8);
        enchant("Unbreaking II", "unbreaking", 2, 15);
        enchant("Power I", "power", 1, 8);
        enchant("Power II", "power", 2, 14);
        enchant("Knockback I", "knockback", 1, 8);
        enchant("Fire Aspect I", "fire_aspect", 1, 12);
        enchant("Flame I", "flame", 1, 12);
        enchant("Fortune I", "fortune", 1, 18);
        enchant("Silk Touch I", "silk_touch", 1, 20);
        enchant("Mending I", "mending", 1, 30);

        enchant("Density I", "density", 1, 25);
        enchant("Density II", "density", 2, 40);
        enchant("Density III", "density", 3, 60);
        enchant("Breach I", "breach", 1, 30);
        enchant("Breach II", "breach", 2, 50);
        enchant("Wind Burst I", "wind_burst", 1, 65);
        enchant("Wind Burst II", "wind_burst", 2, 90);
        enchant("Wind Burst III", "wind_burst", 3, 125);

        enchant("Lunge I", "lunge", 1, 25);
        enchant("Lunge II", "lunge", 2, 45);
        enchant("Lunge III", "lunge", 3, 70);
        enchant("Impaling I", "impaling", 1, 15);
        enchant("Impaling II", "impaling", 2, 25);
        enchant("Impaling III", "impaling", 3, 40);
        enchant("Loyalty I", "loyalty", 1, 20);
        enchant("Loyalty II", "loyalty", 2, 35);
        enchant("Loyalty III", "loyalty", 3, 55);
        enchant("Riptide I", "riptide", 1, 25);
        enchant("Riptide II", "riptide", 2, 45);
        enchant("Riptide III", "riptide", 3, 70);
        enchant("Channeling I", "channeling", 1, 60);

        // SPECIAL
        add(Category.SPECIAL, "Ender Chests x5", Material.ENDER_CHEST, 5, 8);
        add(Category.SPECIAL, "Ender Pearls x16", Material.ENDER_PEARL, 16, 8);
        add(Category.SPECIAL, "Fire Charges x8", Material.FIRE_CHARGE, 8, 6);
        add(Category.SPECIAL, "Golden Apples x2", Material.GOLDEN_APPLE, 2, 10);
        add(Category.SPECIAL, "TNT x4", Material.TNT, 4, 14);
        add(Category.SPECIAL, "Water Bucket", Material.WATER_BUCKET, 1, 2);
        add(Category.SPECIAL, "Lava Bucket", Material.LAVA_BUCKET, 1, 2);
        add(Category.SPECIAL, "Wind Charges x8", Material.WIND_CHARGE, 8, 8);
        add(Category.SPECIAL, "End Crystal", Material.END_CRYSTAL, 1, 35);
        add(Category.SPECIAL, "Snowballs x16", Material.SNOWBALL, 16, 2);
        add(Category.SPECIAL, "Totems of Undying x3", Material.TOTEM_OF_UNDYING, 3, 15);
        add(Category.SPECIAL, "Firework Rockets x15 (Flight Duration 2)",
                Material.FIREWORK_ROCKET, 15, 30);

        shopItems.get(Category.SPECIAL).add(
                new ShopItem("Knockback II Stick", Material.STICK, 1, 25,
                        "knockback", 2, false)
        );

        shopItems.get(Category.SPECIAL).add(
                new ShopItem("Bedrock", Material.BEDROCK, 1, 150,
                        null, 0, true)
        );

        // BLOCKS - all quantities are 32 except obsidian (8); original prices retained
        add(Category.BLOCKS, "Cobblestone x32", Material.COBBLESTONE, 32, 2);
        add(Category.BLOCKS, "Stone x32", Material.STONE, 32, 4);
        add(Category.BLOCKS, "Oak Planks x32", Material.OAK_PLANKS, 32, 3);
        add(Category.BLOCKS, "Spruce Planks x32", Material.SPRUCE_PLANKS, 32, 3);
        add(Category.BLOCKS, "Birch Planks x32", Material.BIRCH_PLANKS, 32, 3);
        add(Category.BLOCKS, "Oak Logs x32", Material.OAK_LOG, 32, 4);
        add(Category.BLOCKS, "Spruce Logs x32", Material.SPRUCE_LOG, 32, 4);
        add(Category.BLOCKS, "Birch Logs x32", Material.BIRCH_LOG, 32, 4);
        add(Category.BLOCKS, "Dirt x32", Material.DIRT, 32, 2);
        add(Category.BLOCKS, "Sand x32", Material.SAND, 32, 3);
        add(Category.BLOCKS, "Gravel x32", Material.GRAVEL, 32, 3);
        add(Category.BLOCKS, "Glass x32", Material.GLASS, 32, 4);
        add(Category.BLOCKS, "Bricks x32", Material.BRICKS, 32, 8);
        add(Category.BLOCKS, "Stone Bricks x32", Material.STONE_BRICKS, 32, 5);
        add(Category.BLOCKS, "End Stone x32", Material.END_STONE, 32, 8);
        add(Category.BLOCKS, "Obsidian x8", Material.OBSIDIAN, 8, 12);

        // REDSTONE
        add(Category.REDSTONE, "Redstone Dust x32", Material.REDSTONE, 32, 5);
        add(Category.REDSTONE, "Redstone Block x8", Material.REDSTONE_BLOCK, 8, 8);
        add(Category.REDSTONE, "Redstone Torch x16", Material.REDSTONE_TORCH, 16, 5);
        add(Category.REDSTONE, "Piston x4", Material.PISTON, 4, 12);
        add(Category.REDSTONE, "Sticky Piston x4", Material.STICKY_PISTON, 4, 16);
        add(Category.REDSTONE, "Observer x4", Material.OBSERVER, 4, 14);
        add(Category.REDSTONE, "Repeater x8", Material.REPEATER, 8, 8);
        add(Category.REDSTONE, "Comparator x8", Material.COMPARATOR, 8, 10);
        add(Category.REDSTONE, "Rail x32", Material.RAIL, 32, 5);
        add(Category.REDSTONE, "Powered Rail x16", Material.POWERED_RAIL, 16, 12);
        add(Category.REDSTONE, "Detector Rail x16", Material.DETECTOR_RAIL, 16, 8);
        add(Category.REDSTONE, "Activator Rail x16", Material.ACTIVATOR_RAIL, 16, 8);
        add(Category.REDSTONE, "Hopper", Material.HOPPER, 1, 18);
        add(Category.REDSTONE, "Crafter", Material.CRAFTER, 1, 25);
        add(Category.REDSTONE, "Dropper", Material.DROPPER, 1, 8);
        add(Category.REDSTONE, "Dispenser", Material.DISPENSER, 1, 10);
        add(Category.REDSTONE, "Daylight Sensor", Material.DAYLIGHT_DETECTOR, 1, 8);
        add(Category.REDSTONE, "Lever x8", Material.LEVER, 8, 3);
        add(Category.REDSTONE, "Stone Button x8", Material.STONE_BUTTON, 8, 3);

        // FOOD
        add(Category.FOOD, "Steak x16", Material.COOKED_BEEF, 16, 5);
        add(Category.FOOD, "Cooked Porkchop x16", Material.COOKED_PORKCHOP, 16, 5);
        add(Category.FOOD, "Cooked Mutton x16", Material.COOKED_MUTTON, 16, 4);
        add(Category.FOOD, "Cooked Chicken x16", Material.COOKED_CHICKEN, 16, 4);
        add(Category.FOOD, "Cooked Salmon x16", Material.COOKED_SALMON, 16, 5);
        add(Category.FOOD, "Cooked Cod x16", Material.COOKED_COD, 16, 4);
        add(Category.FOOD, "Baked Potatoes x16", Material.BAKED_POTATO, 16, 4);
        add(Category.FOOD, "Bread x16", Material.BREAD, 16, 4);
        add(Category.FOOD, "Golden Carrots x16", Material.GOLDEN_CARROT, 16, 8);
        add(Category.FOOD, "Golden Apples x2", Material.GOLDEN_APPLE, 2, 10);

        // FARMING
        add(Category.FARMING, "Wheat Seeds x16", Material.WHEAT_SEEDS, 16, 3);
        add(Category.FARMING, "Beetroot Seeds x16", Material.BEETROOT_SEEDS, 16, 3);
        add(Category.FARMING, "Pumpkin Seeds x16", Material.PUMPKIN_SEEDS, 16, 4);
        add(Category.FARMING, "Melon Seeds x16", Material.MELON_SEEDS, 16, 4);
        add(Category.FARMING, "Wheat x16", Material.WHEAT, 16, 4);
        add(Category.FARMING, "Carrots x16", Material.CARROT, 16, 4);
        add(Category.FARMING, "Potatoes x16", Material.POTATO, 16, 4);
        add(Category.FARMING, "Beetroot x16", Material.BEETROOT, 16, 4);
        add(Category.FARMING, "Bone Meal x16", Material.BONE_MEAL, 16, 5);
        add(Category.FARMING, "Oak Saplings x8", Material.OAK_SAPLING, 8, 4);
        add(Category.FARMING, "Spruce Saplings x8", Material.SPRUCE_SAPLING, 8, 4);
        add(Category.FARMING, "Birch Saplings x8", Material.BIRCH_SAPLING, 8, 4);
        add(Category.FARMING, "Sugar Cane x16", Material.SUGAR_CANE, 16, 5);
        add(Category.FARMING, "Cactus x16", Material.CACTUS, 16, 5);
        add(Category.FARMING, "Bamboo x16", Material.BAMBOO, 16, 5);
        add(Category.FARMING, "Nether Wart x16", Material.NETHER_WART, 16, 6);
        add(Category.FARMING, "Cocoa Beans x16", Material.COCOA_BEANS, 16, 5);
        add(Category.FARMING, "Brown Mushrooms x16", Material.BROWN_MUSHROOM, 16, 4);
        add(Category.FARMING, "Red Mushrooms x16", Material.RED_MUSHROOM, 16, 4);
    }

    private void addIfAvailable(Category category, String name, String materialName,
                                int amount, int price) {
        Material material = Material.matchMaterial(materialName);
        if (material == null) {
            getLogger().warning("Could not add " + name + ": material " +
                    materialName + " is not available on this server version.");
            return;
        }
        add(category, name, material, amount, price);
    }

    private void add(Category category, String name, Material material,
                     int amount, int price) {
        shopItems.get(category).add(
                new ShopItem(name, material, amount, price, null, 0, false)
        );
    }

    private void enchant(String name, String key, int level, int price) {
        shopItems.get(Category.ENCHANTMENTS).add(
                new ShopItem(name, Material.ENCHANTED_BOOK, 1,
                        price, key, level, false)
        );
    }

    // ---------------- GUI ----------------

    private void openMainMenu(Player player) {
        ShopHolder holder = new ShopHolder(null);
        Inventory inventory = Bukkit.createInventory(holder, 27,
                Component.text("Pyro Shop", NamedTextColor.AQUA));
        holder.inventory = inventory;

        int[] slots = {11, 12, 13, 14, 15, 20, 21, 22, 23, 24};
        int index = 0;

        for (Category category : Category.values()) {
            inventory.setItem(slots[index++],
                    createGuiItem(category.icon, category.title,
                            List.of("Click to browse"), NamedTextColor.YELLOW));
        }

        inventory.setItem(26, createGuiItem(Material.EXPERIENCE_BOTTLE,
                "Your XP Balance",
                List.of("Current levels: " + player.getLevel()),
                NamedTextColor.GREEN));

        player.openInventory(inventory);
    }

    private void openCategory(Player player, Category category) {
        ShopHolder holder = new ShopHolder(category);
        Inventory inventory = Bukkit.createInventory(holder, 54,
                Component.text(category.title, NamedTextColor.AQUA));
        holder.inventory = inventory;

        ItemStack pane = createGuiItem(Material.GRAY_STAINED_GLASS_PANE,
                " ", List.of(), NamedTextColor.GRAY);

        // Keep the top row as decoration. The remaining slots hold shop items,
        // with the Back and XP buttons reserved at the bottom.
        for (int i = 0; i < 9; i++) {
            inventory.setItem(i, pane);
        }

        int slot = 9;

        for (ShopItem item : shopItems.get(category)) {
            if (slot == 49 || slot == 53) slot++;
            if (slot > 52) break;

            List<String> lore = new ArrayList<>();
            lore.add(" ");
            lore.add("Quantity: " + item.amount);
            lore.add("Price: " + item.price + " XP levels");
            lore.add(" ");
            lore.add("Click to purchase!");

            if (item.bedrock) {
                lore.add("Lifetime limit: 5 per player");
                lore.add("Purchased: " + getBedrockPurchases(player) + "/5");
            }

            inventory.setItem(slot, createGuiItem(item.material,
                    item.name, lore, NamedTextColor.YELLOW));

            holder.items.put(slot, item);
            slot++;
        }

        inventory.setItem(49, createGuiItem(Material.ARROW,
                "Back", List.of("Return to main menu"), NamedTextColor.WHITE));

        inventory.setItem(53, createGuiItem(Material.EXPERIENCE_BOTTLE,
                "Your XP Balance",
                List.of("Current levels: " + player.getLevel()),
                NamedTextColor.GREEN));

        player.openInventory(inventory);
    }

    private ItemStack createGuiItem(Material material, String name,
                                    List<String> lore, NamedTextColor color) {
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();

        meta.displayName(Component.text(name, color));
        meta.lore(lore.stream()
                .map(line -> Component.text(line, NamedTextColor.GRAY))
                .toList());

        item.setItemMeta(meta);
        return item;
    }

    @EventHandler
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player)) return;
        if (!(event.getInventory().getHolder() instanceof ShopHolder holder)) return;

        event.setCancelled(true);

        if (event.getClickedInventory() != event.getView().getTopInventory()) return;

        int slot = event.getRawSlot();

        if (holder.category == null) {
            Category[] categories = Category.values();
            int[] slots = {11, 12, 13, 14, 15, 20, 21, 22, 23, 24};

            for (int i = 0; i < slots.length; i++) {
                if (slot == slots[i]) {
                    openCategory(player, categories[i]);
                    return;
                }
            }
            return;
        }

        if (slot == 49) {
            openMainMenu(player);
            return;
        }

        ShopItem item = holder.items.get(slot);
        if (item != null) purchase(player, item);
    }

    @EventHandler
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof ShopHolder) {
            event.setCancelled(true);
        }
    }

    // ---------------- PURCHASES ----------------

    private void purchase(Player player, ShopItem item) {
        if (item.bedrock && getBedrockPurchases(player) >= 5) {
            player.sendMessage(Component.text(
                    "You have reached your limit of 5 bedrock purchases!",
                    NamedTextColor.RED));
            player.playSound(player.getLocation(),
                    Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.7f);
            return;
        }

        if (player.getLevel() < item.price) {
            player.sendMessage(Component.text(
                    "You don't have enough XP levels! You need " + item.price + ".",
                    NamedTextColor.RED));
            player.playSound(player.getLocation(),
                    Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.7f);
            return;
        }

        ItemStack purchased = new ItemStack(item.material, item.amount);
        ItemMeta meta = purchased.getItemMeta();

        if (item.enchantment != null) {
            Enchantment enchantment = Registry.ENCHANTMENT.get(
                    NamespacedKey.minecraft(item.enchantment));

            if (enchantment != null) {
                if (meta instanceof EnchantmentStorageMeta bookMeta) {
                    bookMeta.addStoredEnchant(enchantment,
                            item.enchantmentLevel, true);
                    meta = bookMeta;
                } else {
                    // Apply the enchantment directly to special items such as the stick.
                    meta.addEnchant(enchantment, item.enchantmentLevel, true);
                }
            }
        }

        if (item.name.equals("Firework Rockets x15 (Flight Duration 2)") &&
                meta instanceof FireworkMeta fireworkMeta) {
            fireworkMeta.setPower(2);
            meta = fireworkMeta;
        }

        if (item.name.equals("Knockback II Stick")) {
            meta.displayName(Component.text(
                    "Knockback II Stick", NamedTextColor.LIGHT_PURPLE));
            meta.getPersistentDataContainer().set(
                    knockbackStickKey, PersistentDataType.BYTE, (byte) 1);
        }

        purchased.setItemMeta(meta);

        if (!hasInventorySpace(player, purchased)) {
            player.sendMessage(Component.text(
                    "Your inventory is full!", NamedTextColor.RED));
            player.playSound(player.getLocation(),
                    Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.7f);
            return;
        }

        player.setLevel(player.getLevel() - item.price);
        player.getInventory().addItem(purchased);

        if (item.bedrock) {
            data.set("players." + player.getUniqueId() +
                    ".bedrockPurchases", getBedrockPurchases(player) + 1);
            saveData();
        }

        player.showTitle(Title.title(
                Component.text("Purchase Successful!", NamedTextColor.GREEN),
                Component.text(item.name + " purchased!", NamedTextColor.WHITE),
                Title.Times.times(
                        Duration.ofMillis(400),
                        Duration.ofMillis(1800),
                        Duration.ofMillis(500))));

        player.sendMessage(Component.text(
                "✔ Purchase successful! " + item.name +
                        " (-" + item.price + " levels)",
                NamedTextColor.GREEN));

        player.playSound(player.getLocation(),
        Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1f);

        openCategory(player, getOpenCategory(player));
    }

    private Category getOpenCategory(Player player) {
        if (player.getOpenInventory().getTopInventory()
                .getHolder() instanceof ShopHolder holder) {
            return holder.category;
        }
        return Category.SPECIAL;
    }

    private boolean hasInventorySpace(Player player, ItemStack item) {
        Inventory temporary = Bukkit.createInventory(null, 36);
        temporary.setStorageContents(
                player.getInventory().getStorageContents());
        return temporary.addItem(item.clone()).isEmpty();
    }

    // ---------------- PLAYTIME ----------------

    private void startPlaytimeRewards() {
        new BukkitRunnable() {
            @Override
            public void run() {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    UUID uuid = player.getUniqueId();
                    int seconds = playtime.getOrDefault(uuid, 0) + 1;

                    if (seconds >= 300) {
                        seconds = 0;
                        player.giveExpLevels(1);

                        player.playSound(player.getLocation(),
                                Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);

                        showLevelReward(player);
                    }

                    playtime.put(uuid, seconds);
                }
            }
        }.runTaskTimer(this, 20L, 20L);
    }

    private void showLevelReward(Player player) {
        new BukkitRunnable() {
            int step = 0;

            final String[] colours = {
                    "#168B36", "#20A844", "#2DBD50",
                    "#3BD45D", "#42E46A", "#3BD45D",
                    "#2DBD50", "#20A844", "#168B36"
            };

            @Override
            public void run() {
                if (!player.isOnline() || step >= colours.length) {
                    player.sendActionBar(Component.empty());
                    cancel();
                    return;
                }

                player.sendActionBar(Component.text(
                        "+1 level",
                        TextColor.fromHexString(colours[step])));

                step++;
            }
        }.runTaskTimer(this, 0L, 5L);
    }

   private boolean isShopAdmin(org.bukkit.command.CommandSender sender) {

    // Server console always has access.
    if (!(sender instanceof Player player)) {
        return true;
    }

    List<String> admins = data.getStringList("shopAdmins");

    return admins.contains(player.getUniqueId().toString());
}

    // ---------------- PLAYER DATA ----------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();

        playtime.put(uuid, data.getInt(
                "players." + uuid + ".playtimeSeconds", 0));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        savePlayerProgress(event.getPlayer());
    }

    private void savePlayerProgress(Player player) {
        UUID uuid = player.getUniqueId();

        data.set("players." + uuid + ".playtimeSeconds",
                playtime.getOrDefault(uuid, 0));

        saveData();
    }

    private int getBedrockPurchases(Player player) {
        return data.getInt(
                "players." + player.getUniqueId() + ".bedrockPurchases", 0);
    }

    private void startDataSaving() {
        new BukkitRunnable() {
            @Override
            public void run() {
                for (Player player : Bukkit.getOnlinePlayers()) {
                    data.set("players." + player.getUniqueId() +
                            ".playtimeSeconds",
                            playtime.getOrDefault(player.getUniqueId(), 0));
                }
                saveData();
            }
        }.runTaskTimer(this, 1200L, 1200L);
    }

    private void loadData() {
        dataFile = new File(getDataFolder(), "data.yml");

        if (!getDataFolder().exists()) getDataFolder().mkdirs();

        if (!dataFile.exists()) {
            try {
                dataFile.createNewFile();
            } catch (IOException exception) {
                getLogger().severe("Could not create data.yml!");
                exception.printStackTrace();
            }
        }

        data = YamlConfiguration.loadConfiguration(dataFile);
    }

    private void saveData() {
        try {
            data.save(dataFile);
        } catch (IOException exception) {
            getLogger().severe("Could not save player data!");
            exception.printStackTrace();
        }
    }
}

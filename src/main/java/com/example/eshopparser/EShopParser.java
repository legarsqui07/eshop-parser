package com.example.eshopparser;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.ingame.HandledScreen;
import net.minecraft.client.option.KeyBinding;
import net.minecraft.client.util.InputUtil;
import net.minecraft.component.DataComponentTypes;
import net.minecraft.component.type.LoreComponent;
import net.minecraft.item.ItemStack;
import net.minecraft.screen.slot.Slot;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;

import java.io.File;
import java.io.FileWriter;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class EShopParser implements ClientModInitializer {
    
    // Regex pour détecter "Acheter: 47,25" ou "Vendre: 3,82" en ignorant le texte avant/après
    private static final Pattern BUY_PATTERN = Pattern.compile("Acheter[\\s:]*([\\d\\s,.]+)");
    private static final Pattern SELL_PATTERN = Pattern.compile("Vendre[\\s:]*([\\d\\s,.]+)");
    
    // Stockage en mémoire pour permettre l'accumulation au fil des pages
    private static final Map<String, JsonObject> database = new HashMap<>();

    @Override
    public void onInitializeClient() {
        KeyBinding parseKey = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "key.eshopparser.parse",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                "category.eshopparser.general"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (parseKey.wasPressed()) {
                parseActiveScreen(client);
            }
        });
    }

    private void parseActiveScreen(MinecraftClient client) {
        if (!(client.currentScreen instanceof HandledScreen<?> handledScreen)) {
            if (client.player != null) {
                client.player.sendMessage(Text.literal("§c[EShopParser] Ouvrez d'abord un menu de boutique !"), false);
            }
            return;
        }

        int newItemsCount = 0;

        for (Slot slot : handledScreen.getScreenHandler().slots) {
            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) continue;

            // Minecraft 1.21+ utilise les Data Components
            LoreComponent lore = stack.get(DataComponentTypes.LORE);
            if (lore == null) continue;

            String itemName = stack.getName().getString();
            String buyPrice = null;
            String sellPrice = null;

            for (Text line : lore.lines()) {
                String rawText = line.getString(); // Récupère le texte brut sans codes couleur
                
                Matcher buyMatcher = BUY_PATTERN.matcher(rawText);
                if (buyMatcher.find()) {
                    buyPrice = buyMatcher.group(1).replaceAll("\\s+", "").replace(",", ".");
                }
                
                Matcher sellMatcher = SELL_PATTERN.matcher(rawText);
                if (sellMatcher.find()) {
                    sellPrice = sellMatcher.group(1).replaceAll("\\s+", "").replace(",", ".");
                }
            }

            if (buyPrice != null || sellPrice != null) {
                JsonObject itemData = new JsonObject();
                itemData.addProperty("name", itemName);
                if (buyPrice != null) itemData.addProperty("buy_price", Double.parseDouble(buyPrice));
                if (sellPrice != null) itemData.addProperty("sell_price", Double.parseDouble(sellPrice));
                
                // On l'ajoute à la base de données. Hashmap évite les doublons si on relit le même menu.
                database.put(itemName, itemData);
                newItemsCount++;
            }
        }

        saveDatabase(client);
        if (client.player != null) {
            client.player.sendMessage(Text.literal("§a[EShopParser] " + newItemsCount + " items lus. Total base: " + database.size()), false);
        }
    }

    private void saveDatabase(MinecraftClient client) {
        try {
            File dir = new File(client.runDirectory, "eshop_exports");
            if (!dir.exists()) dir.mkdirs();
            
            File file = new File(dir, "prices.json");
            try (FileWriter writer = new FileWriter(file)) {
                // Exporte la HashMap sous forme d'un tableau JSON propre
                Gson gson = new GsonBuilder().setPrettyPrinting().create();
                gson.toJson(database.values(), writer);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
    }
}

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
import net.minecraft.util.Formatting;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class EShopParser implements ClientModInitializer {

    public static final String MOD_ID = "eshop-parser";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    // Regex to detect "Acheter: 47,25" or "Vendre: 3,82"
    private static final Pattern BUY_PATTERN  = Pattern.compile("Acheter[\\s:]*([\\d\\s,.]+)");
    private static final Pattern SELL_PATTERN = Pattern.compile("Vendre[\\s:]*([\\d\\s,.]+)");

    // In-memory database — stacks up the items of several pages
    private static final Map<String, JsonObject> database = new HashMap<>();

    private static KeyBinding parseKeyBinding;
    
    // Security variable for raw GLFW detection (prevents key spamming)
    private static boolean wasKeyPressedLastTick = false;

    @Override
    public void onInitializeClient() {
        LOGGER.info("[EShopParser] Initialisation du mod client...");

        parseKeyBinding = KeyBindingHelper.registerKeyBinding(new KeyBinding(
                "Parse the opened shop page",
                InputUtil.Type.KEYSYM,
                GLFW.GLFW_KEY_O,
                "Eshop-parser"
        ));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.player == null || client.getWindow() == null) return;

            // 1. Getting the configured key (even if modified in options)
            int boundKeyCode = KeyBindingHelper.getBoundKeyOf(parseKeyBinding).getCode();
            
            // Prevents error if kebinding is empty
            if (boundKeyCode == InputUtil.UNKNOWN_KEY.getCode()) return;
            
            long windowHandle = client.getWindow().getHandle();

            // 2. Raw GLFW detection (prevents interception by minecraft screen system)
            boolean isPressedNow = InputUtil.isKeyPressed(windowHandle, boundKeyCode);

            // 3. Triggers only when key is pressed
            if (isPressedNow && !wasKeyPressedLastTick) {
                LOGGER.info("[EShopParser] Touche de parsing enfoncée (Signal brut GLFW).");

                client.player.sendMessage(
                    Text.literal("[EShopParser] Analyse lancée...").formatted(Formatting.GOLD),
                    false
                );

                try {
                    executeParsing(client);
                } catch (Exception e) {
                    LOGGER.error("[EShopParser] Erreur critique imprévue lors du parsing : ", e);
                    client.player.sendMessage(
                        Text.literal("[EShopParser] Erreur critique : " + e.getMessage()).formatted(Formatting.RED),
                        false
                    );
                }
            }

            // 4. Saves the current state for next tick
            wasKeyPressedLastTick = isPressedNow;
        });
    }

    private void executeParsing(MinecraftClient client) {

        // 1. Checking if a screen is open
        if (client.currentScreen == null) {
            LOGGER.warn("[EShopParser] Abandon : aucun menu ouvert.");
            if (client.player != null) {
                client.player.sendMessage(
                    Text.literal("[EShopParser] Annulé : ouvre le menu de la boutique avant d'appuyer sur la touche !").formatted(Formatting.RED),
                    false
                );
            }
            return;
        }

        LOGGER.info("[EShopParser] Interface détectée : " + client.currentScreen.getClass().getName());

        // 2. Checking if the open screen is manipulable
        if (!(client.currentScreen instanceof HandledScreen<?> handledScreen)) {
            LOGGER.warn("[EShopParser] L'écran actuel n'est pas un HandledScreen.");
            if (client.player != null) {
                client.player.sendMessage(
                    Text.literal("[EShopParser] Cet écran ne contient pas d'items exploitables.").formatted(Formatting.RED),
                    false
                );
            }
            return;
        }

        LOGGER.info("[EShopParser] HandledScreen valide. Début du scan des slots...");
        int newItemsCount = 0;

        // 3. Cycling through the slots
        for (Slot slot : handledScreen.getScreenHandler().slots) {
            ItemStack stack = slot.getStack();
            if (stack.isEmpty()) continue;

            // Reading the lore via Data Components (Minecraft 1.21+)
            LoreComponent lore = stack.get(DataComponentTypes.LORE);
            if (lore == null) continue;

            String itemName  = stack.getName().getString();
            String buyPrice  = null;
            String sellPrice = null;

            for (Text line : lore.lines()) {
                String rawText = line.getString();

                Matcher buyMatcher = BUY_PATTERN.matcher(rawText);
                if (buyMatcher.find()) {
                    buyPrice = buyMatcher.group(1).replaceAll("\\s+", "").replace(",", ".");
                }

                Matcher sellMatcher = SELL_PATTERN.matcher(rawText);
                if (sellMatcher.find()) {
                    sellPrice = sellMatcher.group(1).replaceAll("\\s+", "").replace(",", ".");
                }
            }

            // Only register the items that have a defined price
            if (buyPrice != null || sellPrice != null) {
                JsonObject itemData = new JsonObject();
                itemData.addProperty("name", itemName);
                if (buyPrice  != null) itemData.addProperty("buy_price",  Double.parseDouble(buyPrice));
                if (sellPrice != null) itemData.addProperty("sell_price", Double.parseDouble(sellPrice));

                database.put(itemName, itemData);
                newItemsCount++;

                LOGGER.debug("[EShopParser] Item enregistré : {} | buy={} sell={}", itemName, buyPrice, sellPrice);
            }
        }

        LOGGER.info("[EShopParser] Scan terminé. Nouveaux items : {}. Total base : {}", newItemsCount, database.size());

        // 4. Save on the disk
        saveDatabase(client);

        // 5. Feedback to player
        if (client.player != null) {
            client.player.sendMessage(
                Text.literal("[EShopParser] " + newItemsCount + " item(s) lus. Total en base : " + database.size() + " → prices.json mis à jour.").formatted(Formatting.GREEN),
                false
            );
        }
    }

    private void saveDatabase(MinecraftClient client) {
        File dir = new File(client.runDirectory, "eshop_exports");
        if (!dir.exists() && !dir.mkdirs()) {
            LOGGER.error("[EShopParser] Impossible de créer le dossier d'export : {}", dir.getAbsolutePath());
            return;
        }

        File file = new File(dir, "prices.json");
        LOGGER.info("[EShopParser] Écriture du fichier JSON : {}", file.getAbsolutePath());

        try (FileWriter writer = new FileWriter(file)) {
            Gson gson = new GsonBuilder().setPrettyPrinting().create();
            gson.toJson(database.values(), writer);
            LOGGER.info("[EShopParser] prices.json écrit avec succès ({} entrées).", database.size());
        } catch (IOException e) {
            LOGGER.error("[EShopParser] Échec de l'écriture du fichier.", e);
        }
    }
}
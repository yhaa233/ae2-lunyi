package com.dianzhong.lunyi;

import com.dianzhong.lunyi.ae2lunyi;
import net.minecraft.client.Minecraft;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

// This class will not load on dedicated servers. Accessing client side code from here is safe.
@Mod(value = ae2lunyi.MODID, dist = Dist.CLIENT)
// You can use EventBusSubscriber to automatically register all static methods in the class annotated with @SubscribeEvent
@EventBusSubscriber(modid = ae2lunyi.MODID, value = Dist.CLIENT)
public class ae2lunyiClient {
    public ae2lunyiClient(ModContainer container) {
        // Allows NeoForge to create a config screen for this mod's configs.
        // The config screen is accessed by going to the Mods screen > clicking on your mod > clicking on config.
        // Do not forget to add translations for your config options to the en_us.json file.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }

    @SubscribeEvent
    static void onClientSetup(FMLClientSetupEvent event) {
        if (com.dianzhong.lunyi.compat.ae2.Ae2Compat.isAvailable()) {
            event.enqueueWork(() -> {
                appeng.api.client.StorageCellModels.registerModel(
                        com.dianzhong.lunyi.registry.ModItems.VOID_PHASE_O.get(),
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID, "block/void_phase_o"));
                appeng.api.client.StorageCellModels.registerModel(
                        com.dianzhong.lunyi.registry.ModItems.INFINITE_STORAGE_CELL.get(),
                        net.minecraft.resources.ResourceLocation.fromNamespaceAndPath(ae2lunyi.MODID,
                                "block/infinite_storage_cell"));
            });
        }
        // Some client setup code
        ae2lunyi.LOGGER.info("HELLO FROM CLIENT SETUP");
        ae2lunyi.LOGGER.info("MINECRAFT NAME >> {}", Minecraft.getInstance().getUser().getName());
    }
}

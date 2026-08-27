package com.kkllffaa.meteor_litematica_printer;

import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.modules.Category;
import meteordevelopment.meteorclient.systems.modules.Modules;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

public class Addon extends MeteorAddon {
    public static final Logger LOG = LogManager.getLogger("Meteor-Litematica-Printer-Turbo");
    public static final Category CATEGORY = new Category("Printer", new ItemStack(Items.PINK_CARPET));

    @Override
    public void onInitialize() {
        LOG.info("Initializing Meteor Litematica Printer (Turbo) - built for Minecraft 1.21.1");

        Modules.get().add(new Printer());
    }

    @Override
    public String getPackage() {
        return "com.kkllffaa.meteor_litematica_printer";
    }

    @Override
    public void onRegisterCategories() {
        Modules.registerCategory(CATEGORY);
    }
}

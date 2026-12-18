package dev.enchantloop;

import meteordevelopment.meteorclient.addons.MeteorAddon;
import meteordevelopment.meteorclient.systems.modules.Modules;

public final class EnchantLoopAddon extends MeteorAddon {
    @Override public String getPackage() { return "dev.enchantloop"; }
    @Override public void onInitialize() { Modules.get().add(new EnchantLoop()); }
}

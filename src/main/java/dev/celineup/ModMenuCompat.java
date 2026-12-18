package dev.celineup;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import dev.celineup.mc.ConfigScreen;

/** Mod Menu entry point: the "configure" button opens our settings screen. Only loaded when Mod Menu is installed. */
public class ModMenuCompat implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        return ConfigScreen::new;
    }
}

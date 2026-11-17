package com.bioos.modules.kitchen

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.bioos.BioOsApp
import com.bioos.core.module.BioModule
import com.bioos.core.module.ModuleDeps
import com.bioos.ui.kitchen.KitchenLiveScreen

/** Zakładka „Kuchnia” (Kuchnia Live, tekst): rozmowa z asystentem + szkic dania. Stary asystent w Diecie (SmartVoiceNote itd.) zostaje nietknięty. */
class KitchenLiveModule : BioModule {
    override val id = "kitchen"
    override val title = "Kuchnia"

    private lateinit var deps: ModuleDeps

    override fun bind(deps: ModuleDeps) { this.deps = deps }

    @Composable
    override fun RenderScreen() {
        val app = LocalContext.current.applicationContext as BioOsApp
        KitchenLiveScreen(app, navigate = deps.navigateTo)
    }
}

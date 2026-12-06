package dev.instantreload.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.Options;

import dev.instantreload.reload.SmartReload;

/**
 * {@code Options.updateResourcePacks} is what the Resource Packs screen calls on Done; it triggers a reload only when
 * the selected packs changed. We mark that reload as pack-caused so it may be narrowed.
 */
@Mixin(Options.class)
public abstract class OptionsMixin {
	@Inject(method = "updateResourcePacks", at = @At("HEAD"))
	private void instantreload$markPackReload(CallbackInfo ci) {
		SmartReload.armTicket(SmartReload.Source.PACK_SCREEN);
	}
}

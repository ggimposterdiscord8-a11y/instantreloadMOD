package dev.instantreload.mixin;

import java.util.List;

import com.llamalad7.mixinextras.sugar.Local;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.ReloadInstance;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleReloadInstance;

import dev.instantreload.reload.SmartReload;

/**
 * Same target Fabric API's resource loader uses (verified against the 26.3 sources). We run at HEAD so our filtering
 * happens before Fabric sorts in the modded reloaders, which therefore always run.
 */
@Mixin(SimpleReloadInstance.class)
public abstract class SimpleReloadInstanceMixin {
	@ModifyVariable(
			method = "create(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Z)Lnet/minecraft/server/packs/resources/ReloadInstance;",
			at = @At("HEAD"),
			argsOnly = true
	)
	private static List<PreparableReloadListener> instantreload$narrowListeners(
			List<PreparableReloadListener> listeners,
			@Local(argsOnly = true) ResourceManager resourceManager) {
		return SmartReload.filter(listeners, resourceManager);
	}

	@Inject(
			method = "create(Lnet/minecraft/server/packs/resources/ResourceManager;Ljava/util/List;Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;Ljava/util/concurrent/CompletableFuture;Z)Lnet/minecraft/server/packs/resources/ReloadInstance;",
			at = @At("RETURN")
	)
	private static void instantreload$created(CallbackInfoReturnable<ReloadInstance> cir) {
		SmartReload.onCreated(cir.getReturnValue());
	}
}

package dev.instantreload.command;

import java.io.IOException;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;

import dev.instantreload.InstantReloadMod;
import dev.instantreload.config.InstantReloadConfig;
import dev.instantreload.reload.SmartReload;
import dev.instantreload.serverpacks.LocalPackIndex;
import dev.instantreload.serverpacks.StartupPackMover;

/**
 * <ul>
 *   <li>{@code /instantreload}: smart reload, only the systems that changed packs touch</li>
 *   <li>{@code /instantreload full}: a normal vanilla full reload</li>
 *   <li>{@code /instantreload importpacks}: move captured server packs into resourcepacks/ right now</li>
 * </ul>
 */
public final class InstantReloadCommand {
	private InstantReloadCommand() {
	}

	public static void register(CommandDispatcher<FabricClientCommandSource> dispatcher) {
		dispatcher.register(ClientCommands.literal("instantreload")
				.executes(context -> reload(context.getSource(), false))
				.then(ClientCommands.literal("full").executes(context -> reload(context.getSource(), true)))
				.then(ClientCommands.literal("importpacks").executes(context -> importPacks(context.getSource()))));
	}

	private static int reload(FabricClientCommandSource source, boolean full) {
		Minecraft mc = source.getClient();

		if (!full) {
			SmartReload.armTicket(SmartReload.Source.COMMAND);
		}

		mc.reloadResourcePacks();

		source.sendFeedback(Component.literal(full || !InstantReloadConfig.get().smartReload
				? "Instant Reload: reloading everything"
				: "Instant Reload: " + SmartReload.lastSummary()));
		return 1;
	}

	private static int importPacks(FabricClientCommandSource source) {
		LocalPackIndex index = LocalPackIndex.instance();

		if (index == null) {
			source.sendError(Component.literal("Instant Reload is not initialised"));
			return 0;
		}

		try {
			int moved = StartupPackMover.moveAll(index.stagingDir(), index.packsDir(), InstantReloadMod.LOGGER::info);
			index.refreshAsync();
			source.sendFeedback(Component.literal(moved == 0
					? "Instant Reload: no new server packs to import"
					: "Instant Reload: moved " + moved + " server pack(s) into resourcepacks. Open the Resource Packs screen to enable them."));
			return moved;
		} catch (IOException e) {
			InstantReloadMod.LOGGER.warn("Could not import server packs", e);
			source.sendError(Component.literal("Instant Reload: could not import packs (" + e.getMessage() + ")"));
			return 0;
		}
	}
}

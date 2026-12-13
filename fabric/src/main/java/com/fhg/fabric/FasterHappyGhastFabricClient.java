package com.fhg.fabric;

import com.fhg.client.FreeLook;
import com.fhg.client.RideCamera;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;

public class FasterHappyGhastFabricClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		KeyMappingHelper.registerKeyMapping(FreeLook.KEY);
		ClientTickEvents.END_CLIENT_TICK.register(RideCamera::tick);
	}
}

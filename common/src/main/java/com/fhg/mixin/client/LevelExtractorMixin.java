package com.fhg.mixin.client;

import com.fhg.client.RideCamera;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.extract.LevelExtractor;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Hides the rider's own model while the mount and dismount zoom has the camera inside or right up
 * against their head (see {@link RideCamera#hidesRider()}).
 *
 * <p>Vanilla only draws the camera's own entity when the camera is detached. This makes the camera
 * read as attached for that one check, so the rider is skipped exactly as in first person, and
 * nothing else that looks at {@code isDetached} is affected.
 */
@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
	@WrapOperation(
		method = "extractVisibleEntities",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/client/Camera;isDetached()Z"))
	private boolean fhg$hideRiderDuringZoom(Camera camera, Operation<Boolean> original) {
		boolean detached = original.call(camera);
		return detached && !(camera.entity() == Minecraft.getInstance().player && RideCamera.hidesRider());
	}
}

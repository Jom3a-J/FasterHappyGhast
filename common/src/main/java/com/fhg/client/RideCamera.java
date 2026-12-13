package com.fhg.client;

import com.fhg.FhgConfig;

import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.animal.happyghast.HappyGhast;

/**
 * Switches to third person while riding a Happy Ghast, and back to the previous view afterwards,
 * with the camera gliding out from the player's head on mount and back into it on dismount.
 *
 * <p>It only ever switches away from first person: a player who already rides in a third person
 * view keeps it, and nothing is restored for them later. Pressing F5 while riding still works as
 * usual, and counts as the player choosing a view, so dismounting then leaves that view alone
 * instead of overriding it.
 *
 * <p>Mounting and dismounting are polled once per client tick rather than hooked, so every way a
 * ride can end is covered: dismounting, the ghast dying, a teleport, or leaving the world. The zoom
 * itself is per frame: {@code CameraMixin} passes vanilla's third person distance through
 * {@link #zoomDistance(float)}, which eases it in or out. The view only switches back to first
 * person once the zoom-in has reached the player's head, so neither direction ever cuts. While
 * the camera is close to the head, {@code LevelExtractorMixin} leaves the rider undrawn.
 *
 * <p>The zoom can be turned off ({@link FhgConfig#smoothZoom}), which switches the view instantly,
 * and sped up or slowed down ({@link FhgConfig#zoomSpeed}).
 *
 * <p>Client-only. Each platform calls {@link #tick(Minecraft)} from its own client tick event.
 */
public final class RideCamera {
	/** How long each zoom takes at the default speed. The zoom speed option divides these. */
	private static final long ZOOM_OUT_NANOS = 600_000_000L;
	private static final long ZOOM_IN_NANOS = 400_000_000L;

	/**
	 * Below this distance the camera sits inside or right up against the rider's own head. The
	 * player model is drawn without back-face culling, so from in there the screen fills with the
	 * inside of the skin. The rider is hidden instead until the camera has pulled clear.
	 */
	private static final float HIDE_RIDER_BELOW = 1.0F;

	private enum Zoom { NONE, OUT, IN }

	/** The view this class switched to, or null when it has not switched the view. */
	private static CameraType switchedTo;

	/** The view to put back when the ride ends. Only meaningful while {@link #switchedTo} is set. */
	private static CameraType previous;

	private static boolean wasRiding;

	private static Zoom zoom = Zoom.NONE;
	private static long zoomStart;

	/** How long the current zoom takes, fixed when it starts so changing the option mid-zoom cannot jump. */
	private static long zoomNanos;

	/** The distance the current zoom started from. */
	private static float zoomFrom;

	/** The distance handed to the camera last frame, so a new zoom can start exactly there. */
	private static float lastDistance;

	private RideCamera() {
	}

	public static void tick(Minecraft minecraft) {
		LocalPlayer player = minecraft.player;
		boolean riding = isRidingGhast(player);

		if (riding && !wasRiding) {
			onMount(minecraft);
		} else if (!riding && wasRiding) {
			onDismount(minecraft);
		}

		wasRiding = riding;

		if (zoom != Zoom.NONE && minecraft.options.getCameraType() != switchedTo) {
			// The player picked another view mid-zoom. That is their choice now: stop animating,
			// and stop managing the view at all, so nothing is restored over it later.
			zoom = Zoom.NONE;
			switchedTo = null;
			previous = null;
		} else if (zoom == Zoom.IN && (player == null || progress() >= 1.0F)) {
			// Back at the player's head (or there is no world left to animate in): now switch.
			restorePrevious(minecraft);
		}
	}

	/**
	 * The third person camera distance to use this frame, given the one vanilla wants. Called for
	 * the local player's own view only, while a third person view is active.
	 */
	public static float zoomDistance(float vanillaDistance) {
		Minecraft minecraft = Minecraft.getInstance();

		// A ride can end between ticks, and vanilla's distance drops from the ghast's to the player's
		// own on the very next frame. Catch the dismount here rather than at the next tick, so the
		// zoom-in starts from where the camera really was instead of jumping halfway in first.
		// With smooth zoom off there is nothing to start here, and switching the view back mid-frame
		// is better left to the tick.
		if (wasRiding && FhgConfig.get().smoothZoom && !isRidingGhast(minecraft.player)) {
			wasRiding = false;
			onDismount(minecraft);
		}

		float distance = switch (zoom) {
			case NONE -> vanillaDistance;
			case OUT -> {
				float t = progress();

				if (t >= 1.0F) {
					zoom = Zoom.NONE;
					yield vanillaDistance;
				}

				// The target is re-read every frame, so it follows vanilla if the distance changes.
				yield zoomFrom + (vanillaDistance - zoomFrom) * ease(t);
			}
			case IN -> zoomFrom * (1.0F - ease(Math.min(progress(), 1.0F)));
		};

		lastDistance = distance;
		return distance;
	}

	/**
	 * Whether to skip drawing the local player this frame, because the zoom has the camera too close
	 * to (or inside) their head. Called while the camera is detached, after it has been positioned.
	 */
	public static boolean hidesRider() {
		return zoom != Zoom.NONE && lastDistance < HIDE_RIDER_BELOW;
	}

	private static void onMount(Minecraft minecraft) {
		if (zoom == Zoom.IN) {
			// Got back on before the zoom-in finished: turn around from wherever the camera is.
			startZoom(Zoom.OUT, lastDistance);
			return;
		}

		FhgConfig config = FhgConfig.get();
		CameraType current = minecraft.options.getCameraType();

		if (!config.enabled || !config.thirdPersonOnRide || !current.isFirstPerson()) {
			return;
		}

		previous = current;
		switchedTo = CameraType.THIRD_PERSON_BACK;
		setCameraType(minecraft, switchedTo);

		if (config.smoothZoom) {
			startZoom(Zoom.OUT, 0.0F);
		}
	}

	private static void onDismount(Minecraft minecraft) {
		if (switchedTo == null) {
			return;
		}

		// Only undo our own switch. If the player picked a different view while riding, keep it.
		if (minecraft.options.getCameraType() != switchedTo) {
			switchedTo = null;
			previous = null;
			zoom = Zoom.NONE;
			return;
		}

		if (!FhgConfig.get().smoothZoom) {
			restorePrevious(minecraft);
			return;
		}

		// Start from where the camera is now, not from vanilla's distance: that just dropped from
		// the ghast's to the player's own, and starting there would make the camera jump.
		startZoom(Zoom.IN, lastDistance);
	}

	private static void restorePrevious(Minecraft minecraft) {
		if (minecraft.options.getCameraType() == switchedTo) {
			setCameraType(minecraft, previous);
		}

		switchedTo = null;
		previous = null;
		zoom = Zoom.NONE;
	}

	private static boolean isRidingGhast(LocalPlayer player) {
		return player != null && player.getVehicle() instanceof HappyGhast;
	}

	private static void startZoom(Zoom direction, float from) {
		zoom = direction;
		zoomFrom = from;
		zoomStart = System.nanoTime();
		long base = direction == Zoom.OUT ? ZOOM_OUT_NANOS : ZOOM_IN_NANOS;
		zoomNanos = Math.max(1L, (long) (base / FhgConfig.get().zoomSpeed));
		// Until the camera is next positioned, it is where the zoom starts.
		lastDistance = from;
	}

	private static float progress() {
		return (System.nanoTime() - zoomStart) / (float) zoomNanos;
	}

	/** Ease-in-out cubic: starts gently, moves through the middle quickly, settles gently. */
	private static float ease(float t) {
		return t < 0.5F ? 4.0F * t * t * t : 1.0F - (float) Math.pow(-2.0F * t + 2.0F, 3) / 2.0F;
	}

	/** Does what vanilla's F5 handler does, so the change behaves exactly like pressing the key. */
	private static void setCameraType(Minecraft minecraft, CameraType type) {
		CameraType old = minecraft.options.getCameraType();
		minecraft.options.setCameraType(type);

		if (old.isFirstPerson() != type.isFirstPerson()) {
			minecraft.gameRenderer.checkEntityPostEffect(type.isFirstPerson() ? minecraft.getCameraEntity() : null);
		}
	}
}

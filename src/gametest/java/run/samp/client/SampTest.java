package run.samp.client;

import java.io.IOException;
import java.util.List;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;

import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.multiplayer.JoinMultiplayerScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.ServerList;
import net.minecraft.world.phys.Vec3;

import run.samp.client.ui.ClassScreen;
import run.samp.client.ui.NickScreen;
import run.samp.net.FakeServer;
import run.samp.net.raknet.Bits;

/** Joins a local SA-MP peer through the server list and walks on Grove Street. */
public final class SampTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		String live = System.getenv("SAMP_LIVE");
		if (live != null) {
			watch(context, live, System.getenv("SAMP_NICK"));
			return;
		}
		try (FakeServer server = new FakeServer()) {
			run(context, server);
		} catch (IOException error) {
			throw new IllegalStateException(error);
		}
	}

	private static void check(boolean condition, String what) {
		if (!condition) {
			throw new AssertionError(what);
		}
	}

	private static void run(ClientGameTestContext context, FakeServer server) {
		String address = "samp://127.0.0.1:" + server.port();
		ServerData data = context.computeOnClient(client -> {
			ServerList list = new ServerList(client);
			list.load();
			while (list.size() > 0) {
				list.remove(list.get(0));
			}
			list.add(new ServerData("SA-MP", address, ServerData.Type.OTHER), false);
			list.save();
			client.gui.setScreen(new JoinMultiplayerScreen(new TitleScreen()));
			return ((JoinMultiplayerScreen) client.gui.screen()).getServers().get(0);
		});
		context.waitTicks(40);
		context.takeScreenshot("server-list");
		check(data.state() == ServerData.State.SUCCESSFUL, "server list state " + data.state());

		context.runOnClient(client -> ((JoinMultiplayerScreen) client.gui.screen()).join(data));
		context.waitForScreen(NickScreen.class);
		context.waitTicks(2);
		context.takeScreenshot("nick");
		context.runOnClient(client -> ((NickScreen) client.gui.screen()).enter("Carl_Tester"));
		context.waitTicks(1);
		context.takeScreenshot("loading");
		context.waitFor(client -> client.gui.screen() instanceof ClassScreen, 1200);
		context.takeScreenshot("class-selection");
		context.runOnClient(client -> Samp.session().requestSpawn());
		context.waitFor(client -> server.log.contains("spawned"), 200);
		check(context.computeOnClient(client -> client.options.getCameraType()) == net.minecraft.client.CameraType.THIRD_PERSON_BACK, "the view is not from behind");
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
		context.waitTicks(60);
		context.waitFor(client -> Samp.session().settled(), 1200);
		Vec3 start = context.computeOnClient(client -> client.player.position());
		Samp.LOG.info("standing at {}, on ground {}, objects {}", start, context.computeOnClient(c -> c.player.onGround()),
				context.computeOnClient(c -> Samp.session().visibleObjects()));
		check(start.y > 11 && start.y < 14, "fell through the street: " + start);
		context.takeScreenshot("grove-street");
		if (System.getenv("SAMP_EFFECTS") != null) {
			corners(context, server);
			context.runOnClient(client -> client.disconnectFromWorld(net.minecraft.network.chat.Component.literal("done")));
			context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
			context.setScreen(TitleScreen::new);
			return;
		}

		context.getInput().holdKeyFor(options -> options.keyUp, 30);
		Vec3 walked = context.computeOnClient(client -> client.player.position());
		Samp.LOG.info("walked to {}", walked);
		check(walked.distanceTo(start) > 3, "did not walk: " + walked);
		context.runOnClient(client -> client.player.setXRot(25));
		context.waitTicks(10);
		context.takeScreenshot("after-walk");

		for (float yaw : new float[] {-90, 0, 90}) {
			context.runOnClient(client -> {
				client.player.setYRot(yaw);
				client.player.setXRot(-5);
			});
			context.waitTicks(20);
			context.waitFor(client -> Samp.session().settled(), 1200);
			context.takeScreenshot("look-" + (int) yaw);
		}
		context.runOnClient(client -> {
			Samp.session().say("всем привет");
			Samp.session().say("/help me");
		});
		context.waitTicks(10);
		check(server.log.containsAll(List.of("auth true", "join 4057 true true", "chat всем привет", "command /help me")), "server log " + server.log);
		check(server.syncs > 20, "syncs " + server.syncs);
		check(Math.abs(server.lastPosition[1] + context.computeOnClient(c -> c.player.getZ())) < 0.1, "sync position");
		Samp.LOG.info("server log {}, syncs {}", server.log, server.syncs);
		say(context, "/street");
		context.runOnClient(client -> client.player.setYRot(180));
		context.waitTicks(10);
		context.takeScreenshot("cars-and-pickup");
		context.runOnClient(client -> {
			client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
			client.player.setPos(2496, 12.5, 1685);
			client.player.setYRot(175);
			client.player.setXRot(8);
		});
		context.waitTicks(10);
		context.takeScreenshot("animations");
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_FRONT));
		context.waitTicks(10);
		context.takeScreenshot("costume");
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
		say(context, "/street");
		context.getInput().holdKeyFor(options -> options.keyUp, 10);
		context.waitTicks(10);
		check(server.log.contains("pickup 7"), "pickup was not collected: " + server.log);
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitTicks(35);
		context.takeScreenshot("opening-door");
		check(!context.computeOnClient(client -> Samp.session().riding()), "jumped into the seat");
		context.waitFor(client -> Samp.session().riding(), 120);
		context.takeScreenshot("in-car");
		check(server.log.contains("enter 20 0"), "did not enter: " + server.log);
		context.getInput().holdKeyFor(options -> options.keyUp, 40);
		context.waitTicks(5);
		context.takeScreenshot("driving");
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK));
		say(context, "/st 0");
		context.waitTicks(60);
		context.takeScreenshot("headlights");
		context.runOnClient(client -> client.player.setYRot(client.player.getYRot() + 140));
		context.waitTicks(10);
		context.takeScreenshot("headlights-front");
		say(context, "/st 12");
		say(context, "/sw 8");
		context.waitTicks(40);
		context.getInput().holdKey(options -> options.keyDown);
		context.waitTicks(30);
		context.takeScreenshot("wheel-spray");
		context.getInput().releaseKey(options -> options.keyDown);
		say(context, "/sw");
		context.waitTicks(20);
		say(context, "/st");
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
		float[] driven = server.vehiclePosition;
		Samp.LOG.info("drove vehicle {} to {}", server.vehicle, driven);
		check(server.vehicle == 20 && driven != null && Math.hypot(driven[0] - 2489, driven[1] + 1684) > 5, "vehicle did not move");
		check(driven[2] > 11 && driven[2] < 20, "vehicle left the road: " + driven[2]);
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitFor(client -> !Samp.session().riding(), 200);
		context.waitTicks(5);
		context.takeScreenshot("out-of-car");
		check(server.log.contains("exit 20"), "did not leave: " + server.log);
		check(server.stats > 1, "no statistics");

		say(context, "/interior");
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.waitTicks(20);
		context.takeScreenshot("interior");
		Vec3 inside = context.computeOnClient(client -> client.player.position());
		Samp.LOG.info("inside {}", inside);
		check(server.log.contains("interior 17"), "interior was not reported");
		check(Math.abs(inside.y - 1002.55) < 0.6, "fell out of the interior: " + inside);
		say(context, "/st 0");
		context.waitTicks(60);
		context.takeScreenshot("interior-midnight");
		check(context.computeOnClient(c -> Samp.session().sky().light().x) == 1, "the interior is dark at night");
		say(context, "/st");
		say(context, "/street");

		light(context);
		corners(context, server);
		sky(context, server);
		if (System.getenv("SAMP_QUICK") == null) {
			tour(context);
		}
		context.runOnClient(client -> client.disconnectFromWorld(net.minecraft.network.chat.Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null && Samp.session() == null, 400);
		// The test runner postpones the disconnect, so the title screen set by the game is already gone.
		context.setScreen(TitleScreen::new);
	}

	/** Joins a real server named by SAMP_LIVE and photographs what it shows, answering nothing. */
	private static void watch(ClientGameTestContext context, String address, String nick) {
		context.runOnClient(client -> Samp.connect(new TitleScreen(), address, nick));
		for (int i = 0; i < 6; i++) {
			context.waitTicks(100);
			context.takeScreenshot("live-" + i);
			String screen = context.computeOnClient(client -> String.valueOf(client.gui.screen()));
			Samp.LOG.info("live {}: {}", i, screen);
		}
		context.runOnClient(client -> client.disconnectFromWorld(net.minecraft.network.chat.Component.literal("done")));
		context.waitFor(client -> client.level == null && client.getSingleplayerServer() == null, 400);
		context.setScreen(TitleScreen::new);
	}

	/** The local commands /sw and /st, the weather of the server, water at several hours and the paint of a car. */
	private static void sky(ClientGameTestContext context, FakeServer server) {
		context.runOnClient(client -> {
			client.player.setPos(2501, 13.5, 1680);
			client.player.setYRot(-45);
			client.player.setXRot(15);
		});
		context.waitTicks(10);
		context.takeScreenshot("car-paint");
		for (String command : new String[] {"/sw 99", "/st noon", "/sw", "/st 24", "/sw 8", "/st 0"}) {
			say(context, command);
		}
		check(context.computeOnClient(c -> Samp.session().sky().kind()) == 8, "/sw did not change the weather");
		check(context.computeOnClient(c -> Samp.session().sky().hour()) == 0, "/st did not change the hour");
		context.waitTicks(100);
		context.takeScreenshot("weather-rain-midnight");
		server.push(152, new Bits().u8(9));
		server.push(94, new Bits().u8(15));
		context.waitTicks(10);
		check(context.computeOnClient(c -> Samp.session().sky().kind()) == 8, "the server replaced the chosen weather");
		say(context, "/sw");
		say(context, "/st");
		check(context.computeOnClient(c -> Samp.session().sky().kind()) == 9, "the weather of the server did not return");
		check(context.computeOnClient(c -> Samp.session().sky().hour()) == 15, "the hour of the server did not return");
		check(server.log.stream().noneMatch(line -> line.startsWith("command /s") && !line.equals("command /street")),
				"a local command was sent: " + server.log);
		context.waitTicks(100);
		context.takeScreenshot("weather-fog");
		server.push(152, new Bits().u8(1));
		say(context, "/st 12");
		visit(context, "sea-noon", 330, -1885, 10, 0);
		context.waitTicks(80);
		context.takeScreenshot("sea-noon");
		context.runOnClient(client -> {
			client.player.setPos(client.player.getX(), 70, client.player.getZ());
			client.player.setXRot(12);
		});
		context.waitTicks(3);
		context.takeScreenshot("sea-high");
		say(context, "/st 19");
		visit(context, "sea-evening", 330, -1885, 10, 80);
		context.waitTicks(80);
		context.takeScreenshot("sea-evening");
		say(context, "/sw 8");
		say(context, "/st 12");
		context.waitTicks(100);
		context.takeScreenshot("sea-rain");
		say(context, "/sw");
		say(context, "/st");
	}

	/** The effects at several hours in clear weather and in rain, from one place, and what they cost. */
	private static void light(ClientGameTestContext context) {
		context.runOnClient(client -> {
			client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
			client.options.enableVsync().set(false);
			client.options.framerateLimit().set(260);
			client.options.inactivityFpsLimit().set(net.minecraft.client.InactivityFpsLimit.MINIMIZED);
			client.getWindow().setWindowed(1920, 1080);
			client.player.setPos(2490, 13.5, 1668);
			client.player.setYRot(-120);
			client.player.setXRot(6);
		});
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);
		for (int kind : new int[] {1, 8}) {
			say(context, "/sw " + kind);
			for (int hour : new int[] {7, 12, 19, 0}) {
				say(context, "/st " + hour);
				context.waitTicks(90);
				context.takeScreenshot("light-" + (kind == 1 ? "clear-" : "rain-") + hour);
				if (kind == 1 && hour == 0) {
					context.runOnClient(client -> {
						client.player.setPos(2501, 13.5, 1680);
						client.player.setYRot(-150);
					});
					context.waitTicks(20);
					context.takeScreenshot("light-lamps");
					context.runOnClient(client -> {
						client.player.setPos(2490, 13.5, 1668);
						client.player.setYRot(-120);
					});
				}
			}
		}
		context.waitFor(client -> Samp.session().sky().flash() > 0.3f, 600);
		context.takeScreenshot("light-thunder");
		say(context, "/st 12");
		for (int kind : new int[] {9, 19}) {
			say(context, "/sw " + kind);
			context.waitTicks(100);
			context.takeScreenshot(kind == 9 ? "light-fog" : "light-sandstorm");
		}
		say(context, "/sw 1");
		List<Long> frames = new java.util.ArrayList<>();
		net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents.AFTER_RENDER_PASS.register(c -> frames.add(System.nanoTime()));
		for (int hour : new int[] {12, 0}) {
			say(context, "/st " + hour);
			context.waitTicks(80);
			// Short turns one after another, so that other work of the machine touches all three alike.
			java.util.Map<String, List<Long>> spans = new java.util.TreeMap<>();
			for (int round = 0; round < 8; round++) {
				for (String quality : new String[] {"off", "low", "high"}) {
					say(context, "/effects " + quality);
					context.runOnClient(client -> frames.clear());
					context.waitTicks(16);
					context.runOnClient(client -> {
						for (int i = 1; i < frames.size(); i++) {
							spans.computeIfAbsent(quality, key -> new java.util.ArrayList<>()).add(frames.get(i) - frames.get(i - 1));
						}
					});
					if (hour == 12 && round == 0) {
						context.takeScreenshot("effects-" + quality);
					}
				}
			}
			spans.forEach((quality, all) -> {
				java.util.Collections.sort(all);
				Samp.LOG.info("effects {} at {}: {} frames, lower quarter {} us, middle {} us", quality, hour, all.size(),
						all.get(all.size() / 4) / 1000, all.get(all.size() / 2) / 1000);
			});
		}
		check(run.samp.client.render.Atmosphere.on(), "/effects did not switch them on");
		say(context, "/sw");
		say(context, "/st");
		context.runOnClient(client -> {
			client.getWindow().setWindowed(854, 480);
			client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON);
		});
		context.waitTicks(20);
	}

	/** Places where the light is hard: poses, hands, water in the fog, dry ground under a bridge, traffic lights, other cameras. */
	private static void corners(ClientGameTestContext context, FakeServer server) {
		context.runOnClient(client -> client.getWindow().setWindowed(1920, 1080));
		say(context, "/interior");
		stand(context, -25.9, -185.9, 1003.5, 0, 5, net.minecraft.client.CameraType.FIRST_PERSON);
		for (int hour : new int[] {0, 12, 19}) {
			say(context, "/st " + hour);
			for (String quality : new String[] {"low", "high"}) {
				say(context, "/effects " + quality);
				context.waitTicks(20);
				context.takeScreenshot("shop-" + hour + "-" + quality);
			}
		}
		say(context, "/street");
		say(context, "/sw 8");
		say(context, "/st 22");
		stand(context, 2495, -1680, 13.5, 90, 8, net.minecraft.client.CameraType.THIRD_PERSON_BACK);
		context.waitTicks(130);
		context.takeScreenshot("rain-night");
		say(context, "/sw 1");
		say(context, "/st 8");
		server.push(156, new Bits().u8(0));
		stand(context, 2490, -1668, 13.5, -120, 15, net.minecraft.client.CameraType.THIRD_PERSON_BACK);
		// An animation of the server that lies on the ground, then the hands up.
		pose(context, server, "crack", "crckidle1");
		context.waitTicks(30);
		context.takeScreenshot("pose-lying");
		pose(context, server, "ped", "handsup");
		context.waitTicks(30);
		context.takeScreenshot("pose-hands-up");
		pose(context, server, "ped", "seat_idle");
		context.waitTicks(30);
		context.takeScreenshot("pose-sitting");
		server.push(87, new Bits().u16(context.computeOnClient(client -> Samp.session().people().own.id)));
		say(context, "/street");
		say(context, "/st 10");
		stand(context, 2488, -1665, 13.5, 60, 5, net.minecraft.client.CameraType.FIRST_PERSON);
		context.takeScreenshot("hands-sun");
		say(context, "/st 0");
		stand(context, 2519, -1727, 13.5, 60, 0, net.minecraft.client.CameraType.FIRST_PERSON);
		context.waitTicks(60);
		context.takeScreenshot("hands-lamp");
		// A traffic light through its cycle.
		stand(context, 2528, -1733, 13.5, 60, -6, net.minecraft.client.CameraType.FIRST_PERSON);
		for (int i = 0; i < 4; i++) {
			context.takeScreenshot("traffic-light-" + i);
			context.waitTicks(150);
		}
		stand(context, 1480, -1720, 14, 180, -10, net.minecraft.client.CameraType.FIRST_PERSON);
		context.takeScreenshot("windows-night");
		say(context, "/st 12");
		for (int kind : new int[] {9, 19}) {
			say(context, "/sw " + kind);
			stand(context, 330, -1885, 3, 0, 5, net.minecraft.client.CameraType.FIRST_PERSON);
			context.waitTicks(80);
			context.takeScreenshot("water-" + (kind == 9 ? "fog" : "sand"));
		}
		say(context, "/sw 8");
		// The nearest road under a bridge, looking out of it.
		double[] bridge = context.computeOnClient(client -> {
			for (int far = 10; far < 260; far += 4) {
				for (int turn = 0; turn < 64; turn++) {
					double x = 2490 + Math.cos(turn * Math.PI / 32) * far;
					double z = 1668 + Math.sin(turn * Math.PI / 32) * far;
					double road = Samp.session().floor(x, z, 15);
					// Wide enough for a road, and the open sky further on.
					if (!under(x, z, road) || !under(x + 5, z, road) || !under(x - 5, z, road) || !under(x, z + 5, road) || !under(x, z - 5, road)) {
						continue;
					}
					for (int side = 0; side < 2; side++) {
						double outX = x - Math.sin(side * Math.PI / 2) * 14;
						double outZ = z + Math.cos(side * Math.PI / 2) * 14;
						if (Math.abs(Samp.session().floor(outX, outZ, 60) - road) < 1
								&& Math.abs(Samp.session().floor(2 * x - outX, 2 * z - outZ, 60) - road) < 1) {
							return new double[] {x, -z, road, side * 90};
						}
					}
				}
			}
			throw new AssertionError("no bridge");
		});
		Samp.LOG.info("a bridge at {}", java.util.Arrays.toString(bridge));
		stand(context, bridge[0], bridge[1], bridge[2] + 1, (float) bridge[3], 14, net.minecraft.client.CameraType.FIRST_PERSON);
		context.waitTicks(80);
		context.takeScreenshot("dry-under-bridge");
		say(context, "/sw 1");
		say(context, "/st 18");
		context.waitTicks(100);
		// A car on wet asphalt, on grass, and one with a broken engine.
		drive(context, server);
		server.push(157, FakeServer.vector(new Bits(), 2520, -1720, 40));
		server.push(158, FakeServer.vector(new Bits(), 2490, -1670, 13).u8(2));
		context.waitTicks(60);
		context.takeScreenshot("server-camera");
		server.push(162, new Bits());
		server.push(124, new Bits().u32(1));
		context.waitTicks(40);
		context.takeScreenshot("spectating");
		server.push(124, new Bits().u32(0));
		say(context, "/sw");
		say(context, "/st");
		context.runOnClient(client -> client.options.setCameraType(net.minecraft.client.CameraType.FIRST_PERSON));
		context.waitTicks(20);
	}

	/** Drives in circles from the road over the grass and leaves the engine smoking. */
	private static void drive(ClientGameTestContext context, FakeServer server) {
		say(context, "/street");
		say(context, "/sw 8");
		say(context, "/st 12");
		context.runOnClient(client -> {
			client.options.setCameraType(net.minecraft.client.CameraType.THIRD_PERSON_BACK);
			client.player.setYRot(180);
		});
		context.waitTicks(60);
		context.getInput().holdKeyFor(options -> options.keyUp, 10);
		context.waitTicks(10);
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitFor(client -> Samp.session().riding(), 200);
		context.waitTicks(20);
		context.takeScreenshot("car-exhaust");
		context.getInput().holdKey(options -> options.keyUp);
		context.waitTicks(35);
		context.takeScreenshot("car-spray");
		say(context, "/sw 1");
		context.getInput().holdKey(options -> options.keyLeft);
		context.getInput().holdKey(options -> options.keyJump);
		for (int i = 0; i < 4; i++) {
			context.waitTicks(8);
			context.takeScreenshot("car-turn-" + i);
		}
		context.getInput().releaseKey(options -> options.keyUp);
		context.getInput().releaseKey(options -> options.keyLeft);
		context.waitTicks(20);
		context.getInput().releaseKey(options -> options.keyJump);
		for (int health : new int[] {500, 300, 230}) {
			server.push(147, new Bits().u16(20).f32(health));
			context.waitTicks(25);
			context.takeScreenshot("car-health-" + health);
		}
		server.push(147, new Bits().u16(20).f32(1000));
		context.getInput().pressKey(options -> options.keySwapOffhand);
		context.waitFor(client -> !Samp.session().riding(), 200);
	}

	/** A roof stands high over the road at this place. */
	private static boolean under(double x, double z, double road) {
		double roof = Samp.session().floor(x, z, 60);
		return Math.abs(Samp.session().floor(x, z, road + 2) - road) < 0.7 && roof > road + 5 && roof < road + 20;
	}

	private static void pose(ClientGameTestContext context, FakeServer server, String library, String name) {
		int own = context.computeOnClient(client -> Samp.session().people().own.id);
		server.push(86, new Bits().u16(own).string8(library).string8(name).f32(4).bit(true).bit(false).bit(false).bit(true).u32(0));
	}

	/** Puts the player at a place of the game and waits for the world around. */
	private static void stand(ClientGameTestContext context, double x, double y, double z, float yaw, float pitch,
			net.minecraft.client.CameraType camera) {
		context.runOnClient(client -> {
			client.options.setCameraType(camera);
			double floor = Samp.session().floor(x, -y, z);
			client.player.setPos(x, Double.isNaN(floor) ? z : floor + 0.1, -y);
			client.player.setDeltaMovement(Vec3.ZERO);
			client.player.setYRot(yaw);
			client.player.setXRot(pitch);
		});
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.waitTicks(10);
	}

	private static void tour(ClientGameTestContext context) {
		visit(context, "beach", 330, -1790, 90, 180);
		visit(context, "los-santos", 1480, -1720, 100, 180);
		visit(context, "san-fierro", -2300, 900, 160, 150);
		visit(context, "las-venturas", 2040, 1300, 60, 180);
		visit(context, "chiliad", -2320, -1640, 520, 210);
	}

	private static void say(ClientGameTestContext context, String text) {
		context.runOnClient(client -> Samp.session().say(text));
		context.waitTicks(10);
	}

	/** Drops the player at game coordinates and photographs the place once it has loaded. */
	private static void visit(ClientGameTestContext context, String name, double x, double y, double z, float yaw) {
		context.runOnClient(client -> {
			double floor = Samp.session().floor(x, -y, z);
			client.player.setPos(x, floor + 0.1, -y);
			client.player.setDeltaMovement(Vec3.ZERO);
			client.player.setYRot(yaw);
			client.player.setXRot(-3);
		});
		context.waitTicks(20);
		context.waitFor(client -> Samp.session().settled(), 1200);
		context.waitTicks(5);
		Vec3 position = context.computeOnClient(client -> client.player.position());
		Samp.LOG.info("{}: {}, objects {}, on ground {}", name, position, context.computeOnClient(c -> Samp.session().visibleObjects()),
				context.computeOnClient(c -> c.player.onGround()));
		context.takeScreenshot(name);
	}
}

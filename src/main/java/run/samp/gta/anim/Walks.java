package run.samp.gta.anim;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** How the skins of the game walk: data/peds.ide names a group for each, data/animgrp.dat the clips of the groups. */
public final class Walks {
	/** Clips of the walk, the run, the sprint and of standing, and the speeds of the first three in metres per second, by the way they travel. */
	public record Style(String[] clips, double[] speeds) {
	}

	/** Column of peds.ide with the group. */
	private static final int GROUP = 5;
	private static final int KIND = 3;

	/** The group of CJ is not in the file but in the game itself, 0x8AA5A8. */
	public final Style player;
	private final Style man;
	private final Map<String, Style> groups = new HashMap<>();
	private final Map<Integer, String> skins = new HashMap<>();
	private final Set<Integer> women = new HashSet<>();

	public Walks(Path root, Animations animations) throws IOException {
		player = style(animations, "walk_player", "run_player", "sprint_civi", "idle_stance");
		groups.put("player", player);
		String group = null;
		String[] clips = new String[4];
		int count = 0;
		for (String line : lines(root.resolve("data/animgrp.dat"))) {
			if (line.equals("end")) {
				if (group != null && count >= clips.length) {
					groups.put(group, style(animations, clips.clone()));
				}
				group = null;
			} else if (line.indexOf(',') >= 0) {
				String[] f = line.split("\\s*,\\s*");
				group = f[1].equals("ped") ? f[0] : null;
				count = 0;
			} else if (count < clips.length) {
				clips[count++] = line;
			}
		}
		man = groups.getOrDefault("man", player);
		for (String line : lines(root.resolve("data/peds.ide"))) {
			String[] f = line.split("\\s*,\\s*");
			if (f.length > GROUP && f[0].matches("\\d+")) {
				skins.put(Integer.parseInt(f[0]), f[GROUP]);
				if (f[KIND].equals("civfemale") || f[KIND].equals("prostitute")) {
					women.add(Integer.parseInt(f[0]));
				}
			}
		}
	}

	private static Iterable<String> lines(Path path) throws IOException {
		return Files.readAllLines(path, StandardCharsets.ISO_8859_1).stream().map(line -> line.replaceAll("#.*", "").strip().toLowerCase(Locale.ROOT))
				.filter(line -> !line.isEmpty()).toList();
	}

	private static Style style(Animations animations, String... clips) {
		double[] speeds = new double[3];
		for (int i = 0; i < speeds.length; i++) {
			Animation clip = animations.find("ped", clips[i]);
			speeds[i] = clip == null ? 0 : clip.speed();
		}
		return new Style(clips, speeds);
	}

	/** Women drink and dance in their own way. */
	public boolean woman(int skin) {
		return women.contains(skin);
	}

	/** Skins that SA-MP adds have no line in the file and walk like men. */
	public Style of(int skin) {
		Style style = groups.getOrDefault(skins.getOrDefault(skin, "man"), man);
		return style.speeds[0] > 0 && style.speeds[1] > 0 && style.speeds[2] > 0 ? style : man;
	}
}

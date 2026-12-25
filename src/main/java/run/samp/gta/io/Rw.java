package run.samp.gta.io;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/** RenderWare binary stream sections. */
public final class Rw {
	static final int STRUCT = 1;
	public static final int STRING = 2;
	public static final int EXTENSION = 3;
	public static final int TEXTURE = 6;
	static final int MATERIAL = 7;
	public static final int MATERIAL_LIST = 8;
	public static final int FRAME_LIST = 0x0E;
	public static final int GEOMETRY = 0x0F;
	public static final int CLUMP = 0x10;
	public static final int ATOMIC = 0x14;
	public static final int NATIVE_TEXTURE = 0x15;
	public static final int DICTIONARY = 0x16;
	public static final int GEOMETRY_LIST = 0x1A;
	public static final int FRAME_NAME = 0x253F2FE;
	public static final int COLLISION = 0x253F2FA;
	/** Lamps, particles and other extras of a model. */
	public static final int EFFECTS = 0x253F2F8;
	/** Colours of the vertices at night. */
	public static final int NIGHT = 0x253F2F9;
	public static final int BIN_MESH = 0x50E;

	public record Section(int kind, int stamp, ByteBuffer data) {
		public List<Section> children() {
			return sections(data);
		}

		/** 0x36003 for San Andreas files. */
		public int version() {
			return (stamp & 0xFFFF0000) != 0 ? (stamp >>> 14 & 0x3FF00) + 0x30000 : stamp << 8;
		}
	}

	private Rw() {
	}

	public static List<Section> sections(ByteBuffer source) {
		ByteBuffer data = source.duplicate().order(ByteOrder.LITTLE_ENDIAN);
		List<Section> result = new ArrayList<>();
		while (data.remaining() >= 12) {
			int kind = data.getInt();
			int size = data.getInt();
			int stamp = data.getInt();
			if (kind == 0 || size < 0 || size > data.remaining()) {
				break;
			}
			result.add(new Section(kind, stamp, data.slice(data.position(), size).order(ByteOrder.LITTLE_ENDIAN)));
			data.position(data.position() + size);
		}
		return result;
	}

	public static Section find(List<Section> sections, int kind) {
		for (Section section : sections) {
			if (section.kind == kind) {
				return section;
			}
		}
		return null;
	}
}

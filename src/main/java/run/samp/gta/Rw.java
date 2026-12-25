package run.samp.gta;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;

/** RenderWare binary stream sections. */
final class Rw {
	static final int STRUCT = 1;
	static final int STRING = 2;
	static final int EXTENSION = 3;
	static final int TEXTURE = 6;
	static final int MATERIAL = 7;
	static final int MATERIAL_LIST = 8;
	static final int FRAME_LIST = 0x0E;
	static final int GEOMETRY = 0x0F;
	static final int CLUMP = 0x10;
	static final int ATOMIC = 0x14;
	static final int NATIVE_TEXTURE = 0x15;
	static final int DICTIONARY = 0x16;
	static final int GEOMETRY_LIST = 0x1A;
	static final int FRAME_NAME = 0x253F2FE;
	static final int COLLISION = 0x253F2FA;
	static final int BIN_MESH = 0x50E;

	record Section(int kind, int stamp, ByteBuffer data) {
		List<Section> children() {
			return sections(data);
		}

		/** 0x36003 for San Andreas files. */
		int version() {
			return (stamp & 0xFFFF0000) != 0 ? (stamp >>> 14 & 0x3FF00) + 0x30000 : stamp << 8;
		}
	}

	private Rw() {
	}

	static List<Section> sections(ByteBuffer source) {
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

	static Section find(List<Section> sections, int kind) {
		for (Section section : sections) {
			if (section.kind == kind) {
				return section;
			}
		}
		return null;
	}
}

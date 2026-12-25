"""用实体 basic_pitch.tflite 在主机侧跑真推理。

输入：float32 raw（22050Hz 单声道，由 Android 侧同一套 Kotlin 预处理链路导出）
输出：frames.csv（frame,pitch,onset,note 非零概率）+ meta.json
"""
import argparse
import json
import os
import struct
import sys

sys.path.insert(0, r"C:\AI听歌成谱\tools\pylibs")
import numpy as np  # noqa: E402

MODEL = r"C:\AndTools\ml\basic_pitch.tflite"  # 与 models/basic_pitch.tflite 同字节副本（TFLite C 层不吃中文路径）
WINDOW_SAMPLES = 43844
FRAME_HOP = 256
OVERLAP_FRAMES = 30
WINDOW_HOP = WINDOW_SAMPLES - OVERLAP_FRAMES * FRAME_HOP  # 36164
FRAMES_PER_WINDOW = 172
PITCH_COUNT = 88
LOWEST_MIDI = 21
RATE = 22050


def load_raw(path):
    with open(path, "rb") as f:
        b = f.read()
    return np.frombuffer(b, dtype="<f4")


def probe():
    import tensorflow as tf
    it = tf.lite.Interpreter(model_path=MODEL, num_threads=2)
    it.allocate_tensors()
    sig = it.get_signature_list()
    print("SIGNATURE", json.dumps(sig, ensure_ascii=False))
    print("INPUTS", [(d["name"], d["shape"].tolist()) for d in it.get_input_details()])
    print("OUTPUTS", [(d["name"], d["shape"].tolist()) for d in it.get_output_details()])
    return it


def transcribe(it, mono):
    """按 signature 语义取 onset/note，不靠张量名猜。"""
    run = it.get_signature_runner("serving_default")
    sig_in = it.get_signature_list()["serving_default"]["inputs"][0]
    total_frames = max(1, (len(mono) + FRAME_HOP - 1) // FRAME_HOP)
    onset_all = np.zeros((total_frames, PITCH_COUNT), dtype=np.float32)
    note_all = np.zeros((total_frames, PITCH_COUNT), dtype=np.float32)

    write = 0
    w = 0
    while write < total_frames and w * WINDOW_HOP < max(1, len(mono)):
        start = w * WINDOW_HOP
        buf = np.zeros(WINDOW_SAMPLES, dtype=np.float32)
        avail = min(WINDOW_SAMPLES, max(0, len(mono) - start))
        if avail <= 0:
            break
        buf[:avail] = mono[start:start + avail]
        inp = np.ascontiguousarray(buf.reshape(1, WINDOW_SAMPLES, 1), dtype=np.float32)
        out = run(**{sig_in: inp})
        o = np.asarray(out["onset"])[0]
        n = np.asarray(out["note"])[0]
        out_frames = o.shape[0]
        skip = 0 if w == 0 else OVERLAP_FRAMES
        i = skip
        while i < out_frames and write < total_frames:
            onset_all[write, :] = o[i, :PITCH_COUNT]
            note_all[write, :] = n[i, :PITCH_COUNT]
            write += 1
            i += 1
        w += 1
    return onset_all, note_all, total_frames


def write_frames(path, onset, note):
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write("frame,pitch,onset,note\n")
        rows = 0
        for fi in range(onset.shape[0]):
            for p in range(PITCH_COUNT):
                a = float(onset[fi, p])
                b = float(note[fi, p])
                if a < 0.02 and b < 0.02:
                    continue
                f.write("%d,%d,%.5f,%.5f\n" % (fi, p, a, b))
                rows += 1
    return rows


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--raw", required=False)
    ap.add_argument("--outdir", default=r"C:\AI听歌成谱\tools\fixtures\frames")
    ap.add_argument("--tag", default="audio")
    ap.add_argument("--probe", action="store_true")
    args = ap.parse_args()

    if args.probe:
        probe()
        return

    mono = load_raw(args.raw)
    print("samples=%d sec=%.2f peak=%.4f" % (len(mono), len(mono) / RATE, float(np.max(np.abs(mono))) if len(mono) else 0))
    it = probe()
    onset, note, total = transcribe(it, mono)
    os.makedirs(args.outdir, exist_ok=True)
    csv_path = os.path.join(args.outdir, args.tag + ".csv")
    rows = write_frames(csv_path, onset, note)
    meta = {
        "tag": args.tag,
        "samples": int(len(mono)),
        "duration_sec": len(mono) / RATE,
        "total_frames": int(total),
        "peak": float(np.max(np.abs(mono))) if len(mono) else 0.0,
        "onset_max": float(onset.max()) if onset.size else 0.0,
        "note_max": float(note.max()) if note.size else 0.0,
        "onset_frames_above": int((onset.max(axis=1) > 0.3).sum()) if onset.size else 0,
        "note_active_cells": int((note > 0.3).sum()) if note.size else 0,
        "csv_rows": rows,
        "csv": csv_path,
    }
    with open(os.path.join(args.outdir, args.tag + ".meta.json"), "w", encoding="utf-8") as f:
        json.dump(meta, f, ensure_ascii=False, indent=2)
    print(json.dumps(meta, ensure_ascii=False))


if __name__ == "__main__":
    main()

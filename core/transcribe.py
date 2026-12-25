# -*- coding: utf-8 -*-
"""转谱内核：音频 → Basic Pitch → MIDI → music21 量化 → MusicXML。"""
import json
import time
import pathlib

from config import bootstrap_env, ensure_dirs, FFMPEG, WORK

bootstrap_env()
ensure_dirs()

import numpy as np  # noqa: E402

_MODEL = None


def _get_model():
    """Basic Pitch 模型只加载一次，重复调用复用（首次加载较慢）。"""
    global _MODEL
    if _MODEL is None:
        from basic_pitch import ICASSP_2022_MODEL_PATH
        from basic_pitch.inference import Model
        _MODEL = Model(str(ICASSP_2022_MODEL_PATH))
    return _MODEL


def audio_to_midi(audio_path, midi_path, onset_threshold=0.5, frame_threshold=0.3,
                  minimum_note_length=58.0, minimum_frequency=None,
                  maximum_frequency=None, tempo=120.0):
    """音频 → MIDI。返回 (note_events, 耗时秒)。"""
    from basic_pitch.inference import predict
    model = _get_model()
    t0 = time.time()
    model_output, midi_data, note_events = predict(
        str(audio_path),
        model,
        onset_threshold=onset_threshold,
        frame_threshold=frame_threshold,
        minimum_note_length=minimum_note_length,
        minimum_frequency=minimum_frequency,
        maximum_frequency=maximum_frequency,
        melodia_trick=True,
        midi_tempo=tempo,
    )
    removed = suppress_harmonic_ghosts(midi_data)
    midi_data.write(str(midi_path))
    kept_pitches = sorted({int(n.pitch) for inst in midi_data.instruments for n in inst.notes})
    return note_events, time.time() - t0, removed, kept_pitches


def suppress_harmonic_ghosts(midi_data, check_offsets=(12, 19, 24),
                             amp_gain=1.5, overlap_ratio=0.5):
    """去鬼音：删除与更强低音同时发声、且恰为 +12/+19/+24 半音的误检泛音。

    真实钢琴/合成音色的高次谐波会被模型误判成高八度及以上音，
    判定条件为：与某个更强（≥1.5 倍力度）的低音重叠超过 50% 时长。
    返回被删除的音符数量。
    """
    removed = 0
    for inst in midi_data.instruments:
        notes = inst.notes
        if not notes:
            continue
        keep = []
        for n in notes:
            ghost = False
            n_dur = max(n.end - n.start, 1e-6)
            for m in notes:
                if m is n:
                    continue
                if (n.pitch - m.pitch) not in check_offsets:
                    continue
                ov = min(n.end, m.end) - max(n.start, m.start)
                if ov <= 0 or ov / min(n_dur, max(m.end - m.start, 1e-6)) < overlap_ratio:
                    continue
                if m.velocity >= n.velocity * amp_gain:
                    ghost = True
                    break
            if ghost:
                removed += 1
            else:
                keep.append(n)
        inst.notes = keep
    midi_data.instruments = [i for i in midi_data.instruments if i.notes]
    return removed


def midi_to_musicxml(midi_path, xml_path, quantize_divisors=(4, 3), title=None):
    """MIDI → music21 量化 → MusicXML。返回 (score, 元信息 dict)。"""
    from music21 import converter

    t0 = time.time()
    score = converter.parse(str(midi_path))

    for part in score.parts:
        part.quantize(quarterLengthDivisors=quantize_divisors,
                      processOffsets=True, processDurations=True, inPlace=True)

    if title:
        from music21 import metadata
        score.insert(0, metadata.Metadata())
        score.metadata.title = title

    score.write("musicxml", fp=str(xml_path))

    notes = score.recurse().notes
    pitches = [n.pitch.midi for n in notes if hasattr(n, "pitch") and n.pitch is not None]
    try:
        key = score.analyze("key")
        key_name = f"{key.tonic.name} {key.mode}"
    except Exception:
        key_name = "unknown"

    try:
        bpm = float(score.metronomeMarkBoundaries()[0][2].number)
    except Exception:
        bpm = None

    info = {
        "note_count": len(notes),
        "pitch_min": int(min(pitches)) if pitches else None,
        "pitch_max": int(max(pitches)) if pitches else None,
        "distinct_pitches": len(set(pitches)),
        "key": key_name,
        "bpm": bpm,
        "part_count": len(score.parts),
        "musicxml_bytes": pathlib.Path(xml_path).stat().st_size,
        "elapsed": round(time.time() - t0, 2),
    }
    return score, info


def transcribe(audio_path, out_dir=None, name=None, **kwargs):
    """完整链路：音频 → MIDI + MusicXML + 摘要。"""
    audio_path = pathlib.Path(audio_path)
    out_dir = pathlib.Path(out_dir or WORK)
    out_dir.mkdir(parents=True, exist_ok=True)
    name = name or audio_path.stem
    midi_path = out_dir / f"{name}.mid"
    xml_path = out_dir / f"{name}.musicxml"
    json_path = out_dir / f"{name}.json"

    note_events, infer_sec, ghosts, kept_pitches = audio_to_midi(audio_path, midi_path, **kwargs)
    score, info = midi_to_musicxml(midi_path, xml_path, title=name)

    # 校验 MusicXML 能被重新解析
    from music21 import converter
    reparsed = converter.parse(str(xml_path))
    info["musicxml_reparse_ok"] = len(reparsed.recurse().notes) > 0

    info.update({
        "input": str(audio_path),
        "midi": str(midi_path),
        "musicxml": str(xml_path),
        "infer_seconds": round(infer_sec, 2),
        "ghost_removed": ghosts,
        "raw_note_events": len(note_events) - ghosts,
        "raw_pitches": kept_pitches,
    })
    json_path.write_text(json.dumps(info, ensure_ascii=False, indent=2), encoding="utf-8")
    info["json"] = str(json_path)
    return info


if __name__ == "__main__":
    import sys
    p = pathlib.Path(sys.argv[1])
    res = transcribe(p, out_dir=pathlib.Path(sys.argv[2]) if len(sys.argv) > 2 else None)
    print(json.dumps(res, ensure_ascii=False, indent=2))

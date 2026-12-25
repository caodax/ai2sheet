"""生成第 2 步"真实 mp3"素材：类钢琴多音旋律，用 LAME 编码成真 mp3，
再用 ffmpeg（imageio-ffmpeg 自带）解码回 float32 WAV，供 Kotlin 预处理链路消费。
"""
import math
import os
import struct
import subprocess
import sys
import wave

OUT = os.environ.get("AI2SHEET_FIXTURES", r"C:\AI听歌成谱\tools\fixtures")
PYLIBS = r"C:\AI听歌成谱\tools\pylibs"
sys.path.insert(0, PYLIBS)

RATE = 44100


def midi_to_freq(m):
    return 440.0 * (2.0 ** ((m - 69) / 12.0))


NOTES = [(69, 0.00, 0.55), (72, 0.55, 0.55), (76, 1.10, 0.60),
         (67, 1.75, 0.55), (72, 2.30, 0.55), (69, 2.85, 0.70)]


def piano_tone(midi, dur):
    f = midi_to_freq(midi)
    n = int(RATE * dur)
    out = [0.0] * n
    partials = [(1, 0.55), (2, 0.22), (3, 0.12), (4, 0.07), (5, 0.04)]
    for i in range(n):
        t = i / RATE
        att = min(1.0, t / 0.008)
        dec = math.exp(-t * 3.2)
        s = 0.0
        for k, a in partials:
            s += a * math.sin(2 * math.pi * f * k * t) * math.exp(-t * (k - 1) * 1.4)
        out[i] = s * att * dec
    return out


def render(total_sec=4.6):
    n = int(RATE * total_sec)
    buf = [0.0] * n
    for midi, start, dur in NOTES:
        s = int(RATE * start)
        tone = piano_tone(midi, dur)
        for i, v in enumerate(tone):
            j = s + i
            if j >= n:
                break
            buf[j] += v
    peak = max(abs(v) for v in buf) or 1.0
    scale = 0.82 / peak
    return [v * scale for v in buf]


def main():
    os.makedirs(OUT, exist_ok=True)
    import lameenc

    mono = render()
    pcm = b"".join(struct.pack("<h", int(max(-1.0, min(1.0, v)) * 32767)) for v in mono)

    enc = lameenc.Encoder()
    enc.set_bit_rate(192)
    enc.set_in_sample_rate(RATE)
    enc.set_channels(1)
    enc.set_quality(2)
    mp3 = enc.encode(pcm) + enc.flush()
    mp3_path = os.path.join(OUT, "piano_melody.mp3")
    with open(mp3_path, "wb") as f:
        f.write(mp3)
    print("mp3", os.path.getsize(mp3_path), mp3[:3])

    src_wav = os.path.join(OUT, "piano_melody_src.wav")
    with wave.open(src_wav, "wb") as w:
        w.setnchannels(2)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(b"".join(struct.pack("<h", int(max(-1.0, min(1.0, v)) * 32767)) * 2 for v in mono))

    import imageio_ffmpeg
    exe = imageio_ffmpeg.get_ffmpeg_exe()
    decoded = os.path.join(OUT, "piano_melody_decoded.wav")
    cmd = [exe, "-y", "-i", mp3_path, "-ac", "2", "-ar", "44100",
           "-c:a", "pcm_f32le", decoded]
    r = subprocess.run(cmd, capture_output=True)
    print("ffmpeg_exit", r.returncode, os.path.getsize(decoded) if os.path.exists(decoded) else -1)
    if r.returncode != 0:
        print(r.stderr.decode("utf-8", "ignore")[-800:])

    # 立体声 16bit 参考版本（Kotlin 直读，便于对比重采样一致性）
    print("src_wav", os.path.getsize(src_wav))
    print("fixtures", OUT)


if __name__ == "__main__":
    main()

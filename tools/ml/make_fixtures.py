"""生成第 2 步验收用的真实音频素材（本机合成，无网络）。

输出目录默认为 C:\\AI听歌成谱\\tools\\fixtures
"""
import math
import os
import struct
import wave

OUT = os.environ.get("AI2SHEET_FIXTURES", r"C:\AI听歌成谱\tools\fixtures")


def write_wav(path, rate, channels, sampwidth, frames_bytes):
    with wave.open(path, "wb") as w:
        w.setnchannels(channels)
        w.setsampwidth(sampwidth)
        w.setframerate(rate)
        w.writeframes(frames_bytes)


def quad_96k_24bit(duration=3.0):
    rate = 96000
    ch = 4
    dur = duration
    n = int(rate * dur)
    freqs = [440.0, 554.365, 659.255, 349.228]
    amps = [0.30, 0.22, 0.18, 0.26]
    buf = bytearray()
    for i in range(n):
        t = i / rate
        env = min(1.0, t / 0.05) * min(1.0, (dur - t) / 0.05)
        for c in range(ch):
            v = amp = amps[c] * env * math.sin(2 * math.pi * freqs[c] * t)
            iv = int(max(-1.0, min(1.0, v)) * 8388607)
            buf += struct.pack("<i", iv)[0:3]
    return rate, ch, 3, bytes(buf)


def tone(rate=44100, duration=3.0, freq=440.0, ch=1, sampwidth=2, amp=0.35, silence=False):
    n = int(rate * duration)
    buf = bytearray()
    for i in range(n):
        t = i / rate
        v = 0.0 if silence else amp * math.sin(2 * math.pi * freq * t)
        if sampwidth == 2:
            iv = int(max(-1.0, min(1.0, v)) * 32767)
            buf += struct.pack("<h", iv) * ch
        elif sampwidth == 3:
            iv = int(max(-1.0, min(1.0, v)) * 8388607)
            one = struct.pack("<i", iv)[0:3]
            buf += one * ch
        else:
            iv = int(max(-1.0, min(1.0, v)) * 2147483647)
            buf += struct.pack("<i", iv) * ch
    return rate, ch, sampwidth, bytes(buf)


def main():
    os.makedirs(OUT, exist_ok=True)

    r, c, sw, data = quad_96k_24bit(3.0)
    write_wav(os.path.join(OUT, "quad_96k_24bit.wav"), r, c, sw, data)

    r, c, sw, data = tone(44100, 3.0, 440.0, 1, 2, 0.35, False)
    write_wav(os.path.join(OUT, "tone440.wav"), r, c, sw, data)

    r, c, sw, data = tone(48000, 3.0, 440.0, 2, 2, 0.0, True)
    write_wav(os.path.join(OUT, "silent.wav"), r, c, sw, data)

    r, c, sw, data = tone(44100, 1.0, 440.0, 1, 2, 0.35, False)
    write_wav(os.path.join(OUT, "short_1s.wav"), r, c, sw, data)

    open(os.path.join(OUT, "empty.wav"), "wb").close()

    with open(os.path.join(OUT, "unsupported.txt"), "wb") as f:
        f.write(b"this is not audio at all" * 40)

    for name in sorted(os.listdir(OUT)):
        p = os.path.join(OUT, name)
        print(f"{name}\t{os.path.getsize(p)}")


if __name__ == "__main__":
    main()

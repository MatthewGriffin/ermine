"""Draws a Lottie animation from stdin. Writes the milliseconds per frame, then every frame as RGBA."""
import os
import resource
import sys

from PIL import Image
from rlottie_python import LottieAnimation

side, most = int(sys.argv[1]), int(sys.argv[2])
os.sched_setaffinity(0, sorted(os.sched_getaffinity(0))[:2])  # it starts a thread for every core it sees
resource.setrlimit(resource.RLIMIT_DATA, (1 << 30, 1 << 30))
drawing = LottieAnimation.from_data(sys.stdin.read())
frames, rate = drawing.lottie_animation_get_totalframe(), drawing.lottie_animation_get_framerate() or 60
if frames < 1:
    sys.exit(1)
step = max(1, round(rate / 30), -(-frames // most))  # Telegram's 60 a second is more than a small sticker needs
sys.stdout.buffer.write(max(20, round(1000 * step / rate)).to_bytes(4, "big"))
for n in range(0, frames, step):
    raw = drawing.lottie_animation_render(n, width=side, height=side)
    # "BGRa" undoes the see-through parts already being mixed into the colours, which would leave dark edges.
    sys.stdout.buffer.write(Image.frombytes("RGBA", (side, side), bytes(raw), "raw", "BGRa").tobytes())

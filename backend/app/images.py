"""Profile photos: accept only real images, and store a re-encoded copy rather than the uploaded bytes.

Re-encoding drops anything else the file may carry (HTML or script appended to a valid image,
EXIF data such as the GPS position) and the extension comes from the decoded format,
never from what the client claims.
"""

import io

from PIL import Image, ImageOps, ImageSequence, UnidentifiedImageError

FORMATS = {"JPEG": "jpg", "PNG": "png", "WEBP": "webp", "GIF": "gif"}
MAX_BYTES = 5_000_000
MAX_PIXELS = 40_000_000  # per frame, checked before decoding (decompression bombs)
MAX_FRAMES = 300
SIZE = 1024  # longest side once stored: plenty for an avatar and its full-screen view


class InvalidImage(Exception):
    pass


def clean_photo(content: bytes) -> tuple[bytes, str]:
    """Return the re-encoded image and its extension, or raise InvalidImage."""
    try:
        image = Image.open(io.BytesIO(content))
        fmt = image.format
        if fmt not in FORMATS:
            raise InvalidImage("Unsupported image type")
        frames = getattr(image, "n_frames", 1)
        if image.width * image.height > MAX_PIXELS or frames > MAX_FRAMES:
            raise InvalidImage("Image too large")
        out = io.BytesIO()
        if frames > 1:  # animated GIF or WebP: keep the animation
            durations = []
            images = []
            for frame in ImageSequence.Iterator(image):
                durations.append(frame.info.get("duration", 100))
                copy = frame.convert("RGBA")
                copy.thumbnail((SIZE, SIZE))
                images.append(copy)
            images[0].save(out, fmt, save_all=True, append_images=images[1:], duration=durations, loop=0)
        else:
            image = ImageOps.exif_transpose(image)  # keep the orientation the EXIF data gave before dropping it
            image.thumbnail((SIZE, SIZE))
            if fmt == "JPEG" and image.mode not in ("RGB", "L"):
                image = image.convert("RGB")
            image.save(out, fmt, **({"quality": 90} if fmt in ("JPEG", "WEBP") else {}))
        return out.getvalue(), FORMATS[fmt]
    except InvalidImage:
        raise
    except (UnidentifiedImageError, Image.DecompressionBombError, OSError, SyntaxError, ValueError, EOFError) as e:
        raise InvalidImage("Not a valid image") from e

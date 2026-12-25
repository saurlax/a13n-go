"""Pure Monty helpers. Each returns a step for mobile_batch without touching the screen."""


def draw_path(d, duration_ms=600):
    return {"action": "path", "d": d, "duration_ms": duration_ms}


def draw_polyline(points, closed=False, duration_ms=600):
    if len(points) < 2:
        raise ValueError("Provide at least two points")
    x, y = points[0]
    d = f"M{x:.3f} {y:.3f}"
    for x, y in points[1:]:
        d += f"L{x:.3f} {y:.3f}"
    return draw_path(d + ("Z" if closed else ""), duration_ms)


def draw_rect(x, y, width, height, duration_ms=600):
    if width <= 0 or height <= 0:
        raise ValueError("Use positive dimensions")
    return draw_polyline([(x, y), (x + width, y), (x + width, y + height), (x, y + height)], True, duration_ms)


def draw_ellipse(cx, cy, rx, ry, duration_ms=600):
    if rx <= 0 or ry <= 0:
        raise ValueError("Use positive radii")
    # Four cubic arcs with horizontal and vertical tangents.
    a, b = rx * 0.55228475, ry * 0.55228475
    d = f"M{cx + rx:.3f} {cy:.3f}"
    for x1, y1, x2, y2, x, y in [
        (rx, b, a, ry, 0, ry), (-a, ry, -rx, b, -rx, 0),
        (-rx, -b, -a, -ry, 0, -ry), (a, -ry, rx, -b, rx, 0),
    ]:
        d += f"C{cx + x1:.3f} {cy + y1:.3f} {cx + x2:.3f} {cy + y2:.3f} {cx + x:.3f} {cy + y:.3f}"
    return draw_path(d + "Z", duration_ms)


def draw_circle(cx, cy, radius, duration_ms=600):
    return draw_ellipse(cx, cy, radius, radius, duration_ms)

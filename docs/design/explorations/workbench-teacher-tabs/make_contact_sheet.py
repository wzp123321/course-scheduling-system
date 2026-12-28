"""把探索示意图拼成一张可快速浏览的总览图。只处理本地设计稿。"""

from pathlib import Path

from PIL import Image, ImageDraw, ImageFont


ROOT = Path(__file__).resolve().parent
SHOTS = ROOT / "shots"
OUTPUT = ROOT / "overview-board.png"

BG = "#eef2f7"
INK = "#182234"
MUTED = "#66758b"
BORDER = "#dce3ec"
WHITE = "#ffffff"
ACCENT = "#2b62e6"

FONT_REGULAR = r"C:\Windows\Fonts\msyh.ttc"
FONT_BOLD = r"C:\Windows\Fonts\msyhbd.ttc"


def font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(FONT_BOLD if bold else FONT_REGULAR, size)


def rounded_paste(canvas: Image.Image, source: Image.Image, xy: tuple[int, int], radius: int) -> None:
    mask = Image.new("L", source.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, source.width, source.height), radius=radius, fill=255)
    canvas.paste(source, xy, mask)


def wrap_text(draw: ImageDraw.ImageDraw, text: str, max_width: int, text_font: ImageFont.FreeTypeFont) -> list[str]:
    lines: list[str] = []
    current = ""
    for character in text:
        if draw.textlength(current + character, font=text_font) > max_width and current:
            lines.append(current)
            current = character
        else:
            current += character
    if current:
        lines.append(current)
    return lines


items = [
    ("today", "01  今日课程", "课表是主角，每节课旁边直接办理"),
    ("overview", "02  月度概况", "两个核心数字，配近 6 个月逐月对照"),
    ("detail-course", "03  月度明细 · 课程", "按月查找；待记录课次仍可直接办理"),
    ("detail-bill", "04  月度明细 · 收费", "按收款日期归属，同时保留账单月份"),
    ("students", "05  学生与课程", "先找学生、看课程；完整资料维护留在后台"),
]

PADDING = 48
COLUMNS = 2
GAP = 28
SCREEN_WIDTH = 918
SCREEN_HEIGHT = 574
LABEL_HEIGHT = 60
TILE_HEIGHT = LABEL_HEIGHT + SCREEN_HEIGHT
HEADER_HEIGHT = 132
ROW_GAP = 28

canvas_width = PADDING * 2 + COLUMNS * SCREEN_WIDTH + (COLUMNS - 1) * GAP
canvas_height = HEADER_HEIGHT + 3 * TILE_HEIGHT + 2 * ROW_GAP + PADDING
canvas = Image.new("RGB", (canvas_width, canvas_height), BG)
draw = ImageDraw.Draw(canvas)

draw.text((PADDING, 32), "教师工作台 · 左侧导航方向", font=font(34, True), fill=INK)
draw.text(
    (PADDING, 85),
    "把入口收进左侧栏，把首屏留给当天课程；工作台与管理后台用老师旁的图标按钮切换。",
    font=font(17),
    fill=MUTED,
)

for index, (name, title, subtitle) in enumerate(items):
    row, column = divmod(index, COLUMNS)
    x = PADDING + column * (SCREEN_WIDTH + GAP)
    y = HEADER_HEIGHT + row * (TILE_HEIGHT + ROW_GAP)

    draw.text((x + 2, y + 1), title, font=font(20, True), fill=INK)
    draw.text((x + 2, y + 30), subtitle, font=font(14), fill=MUTED)

    shot = Image.open(SHOTS / f"{name}.png").convert("RGB")
    shot = shot.resize((SCREEN_WIDTH, SCREEN_HEIGHT), Image.Resampling.LANCZOS)
    image_y = y + LABEL_HEIGHT
    # 浅边框和轻微错位阴影让每张桌面稿有明确边界，不改变截图内容。
    shadow = Image.new("RGBA", (SCREEN_WIDTH + 8, SCREEN_HEIGHT + 8), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle((4, 5, SCREEN_WIDTH + 4, SCREEN_HEIGHT + 5), radius=14, fill=(24, 34, 52, 18))
    canvas.paste(shadow, (x - 4, image_y - 3), shadow)
    rounded_paste(canvas, shot, (x, image_y), 12)
    draw.rounded_rectangle((x, image_y, x + SCREEN_WIDTH - 1, image_y + SCREEN_HEIGHT - 1), radius=12, outline=BORDER, width=1)

# 第六格用文字说明布局依据，补足两列网格。
note_x = PADDING + SCREEN_WIDTH + GAP
note_y = HEADER_HEIGHT + 2 * (TILE_HEIGHT + ROW_GAP) + LABEL_HEIGHT
note_width = SCREEN_WIDTH
note_height = SCREEN_HEIGHT
draw.rounded_rectangle(
    (note_x, note_y, note_x + note_width - 1, note_y + note_height - 1),
    radius=14,
    fill=WHITE,
    outline=BORDER,
    width=1,
)
draw.text((note_x + 44, note_y + 38), "为什么这样排", font=font(24, True), fill=INK)
draw.line((note_x + 44, note_y + 86, note_x + 112, note_y + 86), fill=ACCENT, width=3)
notes = [
    ("日历产品的方式", "当天课表占据首屏，不再让指标卡和图表挤到它前面。"),
    ("效率工具的方式", "核心视图与跨端切换都在左侧；主区少重复，整体更紧凑。"),
    ("财务看板的方式", "两个核心数字配逐月对照；明细下沉一层，日期口径写明。"),
    ("教育业务的方式", "状态和动作贴着学生、课次走；退款、漏点用教师听得懂的话。"),
]
cursor_y = note_y + 116
for heading, body in notes:
    draw.text((note_x + 44, cursor_y), heading, font=font(16, True), fill=ACCENT)
    cursor_y += 29
    for line in wrap_text(draw, body, note_width - 88, font(15)):
        draw.text((note_x + 44, cursor_y), line, font=font(15), fill=MUTED)
        cursor_y += 25
    cursor_y += 17

draw.text(
    (PADDING, canvas_height - 34),
    "探索稿 · 所有姓名、金额与日期均为虚构数据 · 可打开 index.html 点击查看",
    font=font(13),
    fill="#8b98aa",
)

canvas.save(OUTPUT, "PNG", optimize=True)
print(f"Wrote {OUTPUT} ({canvas.width}x{canvas.height})")

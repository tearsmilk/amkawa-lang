"""Claude-like look (shared with Каппа): warm ivory / charcoal surfaces, terracotta accent, serif headings."""

LIGHT = dict(
    bg="#FAF9F5", sidebar="#F0EEE6", card="#FFFFFF", border="#E3DFD3", text="#141413",
    muted="#6F6E69", accent="#D97757", accent_hover="#C6613F", accent_text="#FFFFFF",
    selected="#E6E2D6", hover="#E9E6DC", groove="#E3DFD3", input="#FFFFFF", ok="#4E8A5A",
    warn="#B5642E", meter_bg="#ECE9E0",
    code_bg="#F3F1EA", code_inline="#B5532F", tag_bg="#F6E7DF", callout_bg="#F6F4EE", editor="#FFFFFF",
    code_style="default",
)

DARK = dict(
    bg="#262624", sidebar="#1F1E1D", card="#30302E", border="#3E3D39", text="#F4F2EC",
    muted="#A6A39A", accent="#D97757", accent_hover="#E08A6D", accent_text="#FFFFFF",
    selected="#3A3936", hover="#34332F", groove="#4A4944", input="#262624", ok="#7BB487",
    warn="#E59866", meter_bg="#3A3936",
    code_bg="#1F1E1D", code_inline="#E8A487", tag_bg="#45342C", callout_bg="#2B2A28", editor="#262624",
    code_style="github-dark",
)

# Onyx — чёрный металл: графит, вороненая сталь, серебристые акценты с металлическим отливом.
_STEEL = "qlineargradient(x1:0, y1:0, x2:0, y2:1, stop:0 #EEF0F4, stop:0.48 #B4B9C3, stop:0.52 #9EA4AF, stop:1 #6F747E)"
_STEEL_HOVER = "qlineargradient(x1:0, y1:0, x2:0, y2:1, stop:0 #FFFFFF, stop:0.48 #CDD1D8, stop:0.52 #B7BCC5, stop:1 #858A94)"
ONYX = dict(
    bg="#0C0C0E", sidebar="#111114", card="#17171B", border="#2A2A31", text="#E9EAEE",
    muted="#8B8D96", accent="#BFC4CD", accent_hover="#E2E5EA", accent_text="#0C0C0E",
    selected="#24242A", hover="#1C1C21", groove="#33343B", input="#141417", ok="#8FC9A0",
    warn="#D9A066", meter_bg="#1E1E23",
    code_bg="#141417", code_inline="#C9CED8", tag_bg="#2A2B31", callout_bg="#141417", editor="#0F0F12",
    code_style="github-dark",
    extra=f"""
#Sidebar {{ background: qlineargradient(x1:0, y1:0, x2:1, y2:1, stop:0 #17171B, stop:0.6 #0F0F12, stop:1 #0B0B0D);
    border-right: 1px solid #2E2F36; }}
#RightPanel {{ background: qlineargradient(x1:1, y1:0, x2:0, y2:1, stop:0 #17171B, stop:1 #0E0E11); border-left: 1px solid #2E2F36; }}
#Epsilon, #Spark {{ color: #D3D7DE; }}
#Card {{ background: qlineargradient(x1:0, y1:0, x2:0, y2:1, stop:0 #1B1B20, stop:1 #131317); border: 1px solid #2E2F36; }}
QPushButton {{ background: qlineargradient(x1:0, y1:0, x2:0, y2:1, stop:0 #1E1F24, stop:1 #141418); border: 1px solid #2F3037; }}
QPushButton:hover {{ background: qlineargradient(x1:0, y1:0, x2:0, y2:1, stop:0 #2A2B31, stop:1 #1A1A1F); }}
QPushButton#Accent, QPushButton#Primary, QPushButton#PlayButton {{ background: {_STEEL}; color: #0C0C0E; border: 1px solid #5B5F68; }}
QPushButton#Accent:hover, QPushButton#Primary:hover, QPushButton#PlayButton:hover {{ background: {_STEEL_HOVER}; }}
QPushButton#Link, QPushButton#NavButton {{ background: transparent; border: none; }}
QPushButton#NavButton:checked, QPushButton#NavButton:hover {{ background: #1C1C21; }}
QPushButton#Ghost {{ background: transparent; border: 1px dashed #33343B; }}
QSlider::sub-page:horizontal, QProgressBar::chunk {{ background: {_STEEL}; }}
QSlider::handle:horizontal {{ background: {_STEEL}; border: 1px solid #5B5F68; }}
QCheckBox::indicator:checked {{ background: {_STEEL}; border: 1px solid #5B5F68; }}
#DocTabs QTabBar::tab:selected {{ border-bottom: 2px solid #C9CED8; }}
""",
)

THEMES = {"light": LIGHT, "dark": DARK, "onyx": ONYX}


def with_wallpaper(c, opacity):
    """Поверх обоев панели полупрозрачные: opacity — непрозрачность панелей 0…1."""
    def rgba(hex_color, a):
        h = hex_color.lstrip("#")
        return f"rgba({int(h[0:2], 16)}, {int(h[2:4], 16)}, {int(h[4:6], 16)}, {int(a * 255)})"
    a = max(0.3, min(1.0, opacity))
    return f"""
#Sidebar {{ background: {rgba(c['sidebar'], a)}; }}
#RightPanel, #BookNav {{ background: {rgba(c['sidebar'], a)}; }}
#BookToc {{ background: {rgba(c['bg'], a)}; }}
#Editor, QPlainTextEdit#Editor {{ background: {rgba(c['editor'], a)}; }}
#Reader, #BookReader {{ background: {rgba(c['bg'], a)}; }}
QScrollArea, #MainInner {{ background: transparent; }}
#DocTabs::pane {{ background: transparent; }}
#DocTabs QTabBar {{ background: {rgba(c['bg'], min(1.0, a + 0.08))}; }}
#Card {{ background: {rgba(c['card'], min(1.0, a + 0.05))}; }}
"""


SERIF = '"Georgia", "Tiempos Text", "Times New Roman", serif'


def stylesheet(c):
    return f"""
* {{ color: {c['text']}; font-size: 13px; }}
QMainWindow, #Main {{ background: {c['bg']}; }}
QScrollArea, #MainInner {{ background: {c['bg']}; border: none; }}
#Sidebar {{ background: {c['sidebar']}; border-right: 1px solid {c['border']}; }}
#Logo {{ font-family: {SERIF}; font-size: 21px; }}
#Spark {{ color: {c['accent']}; font-size: 22px; }}
#Epsilon {{ color: {c['accent']}; font-family: {SERIF}; font-style: italic; font-size: 30px; padding-bottom: 3px; }}
#Section {{ color: {c['muted']}; font-size: 11px; font-weight: 600; letter-spacing: 1px; }}
#Title {{ font-family: {SERIF}; font-size: 30px; }}
#CardTitle {{ font-family: {SERIF}; font-size: 18px; }}
#Muted, QLabel[muted="true"] {{ color: {c['muted']}; }}
#Status {{ color: {c['muted']}; }}
#StatusOk {{ color: {c['ok']}; }}
#StatusWarn {{ color: {c['warn']}; }}
#Card {{ background: {c['card']}; border: 1px solid {c['border']}; border-radius: 14px; }}
#Card QLabel {{ background: transparent; }}

QListWidget {{ background: transparent; border: none; outline: none; }}
QListWidget::item {{ border-radius: 9px; padding: 0px; margin: 1px 0px; }}
QListWidget::item:hover {{ background: {c['hover']}; }}
QListWidget::item:selected {{ background: {c['selected']}; }}
#ModelName {{ font-size: 14px; }}
#ModelInfo {{ color: {c['muted']}; font-size: 11px; }}

QPushButton {{
    background: {c['card']}; border: 1px solid {c['border']}; border-radius: 9px;
    padding: 7px 14px;
}}
QPushButton:hover {{ background: {c['hover']}; }}
QPushButton:disabled {{ color: {c['muted']}; }}
QPushButton#Primary {{
    background: {c['accent']}; color: {c['accent_text']}; border: none; font-weight: 600;
    border-radius: 12px; padding: 12px 26px; font-size: 15px;
}}
QPushButton#Primary:hover {{ background: {c['accent_hover']}; }}
QPushButton#Primary[active="true"] {{ background: {c['text']}; color: {c['bg']}; }}
QPushButton#Accent {{ background: {c['accent']}; color: {c['accent_text']}; border: none; font-weight: 600; }}
QPushButton#Accent:hover {{ background: {c['accent_hover']}; }}
QPushButton#Accent:disabled {{ background: {c['groove']}; }}
QPlainTextEdit {{
    background: {c['input']}; border: 1px solid {c['border']}; border-radius: 8px; padding: 6px 8px;
}}
QPlainTextEdit:focus {{ border: 1px solid {c['accent']}; }}
QPushButton#Ghost {{ background: transparent; border: 1px dashed {c['border']}; color: {c['muted']}; }}
QPushButton#Ghost:hover {{ background: {c['hover']}; color: {c['text']}; }}
QPushButton#Link {{ background: transparent; border: none; color: {c['muted']}; padding: 4px 6px; }}
QPushButton#Link:hover {{ color: {c['accent']}; }}

QComboBox, QLineEdit, QDoubleSpinBox, QSpinBox {{
    background: {c['input']}; border: 1px solid {c['border']}; border-radius: 8px; padding: 6px 10px;
    min-height: 18px;
}}
QComboBox:focus, QLineEdit:focus, QDoubleSpinBox:focus, QSpinBox:focus {{ border: 1px solid {c['accent']}; }}
QComboBox::drop-down {{ border: none; width: 22px; }}
QComboBox QAbstractItemView {{
    background: {c['card']}; border: 1px solid {c['border']}; selection-background-color: {c['selected']};
    selection-color: {c['text']}; outline: none;
}}

QSlider::groove:horizontal {{ height: 4px; background: {c['groove']}; border-radius: 2px; }}
QSlider::sub-page:horizontal {{ background: {c['accent']}; border-radius: 2px; }}
QSlider::handle:horizontal {{
    background: {c['card']}; border: 2px solid {c['accent']}; width: 12px; height: 12px;
    margin: -6px 0; border-radius: 8px;
}}

QCheckBox {{ spacing: 8px; }}
QCheckBox::indicator {{
    width: 16px; height: 16px; border-radius: 5px; border: 1px solid {c['border']}; background: {c['input']};
}}
QCheckBox::indicator:checked {{ background: {c['accent']}; border: 1px solid {c['accent']}; }}

QProgressBar {{ background: {c['meter_bg']}; border: none; border-radius: 4px; height: 8px; text-align: center; }}
QProgressBar::chunk {{ background: {c['accent']}; border-radius: 4px; }}

QScrollBar:vertical {{ background: transparent; width: 10px; margin: 2px; }}
QScrollBar::handle:vertical {{ background: {c['groove']}; border-radius: 4px; min-height: 30px; }}
QScrollBar::add-line, QScrollBar::sub-line {{ height: 0; }}
QTabWidget::pane {{ border: none; }}
QTabBar::tab {{ background: transparent; padding: 6px 14px; color: {c['muted']}; border-bottom: 2px solid transparent; }}
QTabBar::tab:selected {{ color: {c['text']}; border-bottom: 2px solid {c['accent']}; }}
QDialog {{ background: {c['bg']}; }}
QTreeView, QListWidget#Plain, QTableWidget {{ background: transparent; border: none; outline: none; }}
QTreeView::item {{ padding: 4px 2px; border-radius: 6px; }}
QTreeView::item:hover {{ background: {c['hover']}; }}
QTreeView::item:selected {{ background: {c['selected']}; color: {c['text']}; }}
QTreeView::branch {{ background: transparent; }}
QTreeView::branch:selected {{ background: transparent; }}
QHeaderView::section {{ background: {c['bg']}; color: {c['muted']}; border: none; border-bottom: 1px solid {c['border']};
    padding: 6px 8px; font-size: 11px; font-weight: 600; }}
QTableWidget {{ gridline-color: {c['border']}; }}
QTableWidget::item {{ padding: 6px; }}
QTableWidget::item:selected {{ background: {c['selected']}; color: {c['text']}; }}
#NavButton {{ background: transparent; border: none; text-align: left; padding: 7px 10px; border-radius: 8px; }}
#NavButton:hover {{ background: {c['hover']}; }}
#NavButton:checked {{ background: {c['selected']}; }}
#DocTabs QTabBar::tab {{ background: transparent; color: {c['muted']}; padding: 8px 14px; margin-right: 2px;
    border: none; border-bottom: 2px solid transparent; }}
#DocTabs QTabBar::tab:selected {{ color: {c['text']}; border-bottom: 2px solid {c['accent']}; }}
#DocTabs QTabBar::tab:hover {{ color: {c['text']}; }}
#DocTabs::pane {{ border: none; border-top: 1px solid {c['border']}; }}
#Editor {{ background: {c['editor']}; border: none; selection-background-color: {c['tag_bg']}; selection-color: {c['text']}; }}
#Reader {{ background: {c['bg']}; border: none; }}
#RightPanel {{ background: {c['sidebar']}; border-left: 1px solid {c['border']}; }}
#NoteTitle {{ font-family: {SERIF}; font-size: 22px; background: transparent; border: none; padding: 0; }}
#Segment QPushButton {{ border-radius: 0; padding: 5px 12px; font-size: 12px; }}
#Segment QPushButton:first-child {{ border-top-left-radius: 8px; border-bottom-left-radius: 8px; }}
#Segment QPushButton:last-child {{ border-top-right-radius: 8px; border-bottom-right-radius: 8px; }}
#Segment QPushButton:checked {{ background: {c['selected']}; }}
QMenu {{ background: {c['card']}; border: 1px solid {c['border']}; padding: 6px; border-radius: 10px; }}
QMenu::item {{ padding: 6px 18px 6px 10px; border-radius: 6px; }}
QMenu::item:selected {{ background: {c['selected']}; color: {c['text']}; }}
QMenu::separator {{ height: 1px; background: {c['border']}; margin: 4px 6px; }}
QSplitter::handle {{ background: {c['border']}; }}
QListWidget::indicator, QTreeView::indicator {{
    width: 15px; height: 15px; border-radius: 5px; border: 1px solid {c['muted']}; background: {c['input']};
}}
QListWidget::indicator:checked, QTreeView::indicator:checked {{ background: {c['accent']}; border: 1px solid {c['accent']}; }}
QPlainTextEdit#Editor {{ padding: 0; }}
#MediaStage {{ background: {c['code_bg']}; border: 1px solid {c['border']}; border-radius: 12px; }}
#MediaStage > QWidget > QLabel {{ background: transparent; }}
#MediaCover {{ font-size: 72px; color: {c['muted']}; background: {c['code_bg']}; border-radius: 12px; }}
QPushButton#PlayButton {{ background: {c['accent']}; color: {c['accent_text']}; border: none; border-radius: 19px;
    padding: 0; font-size: 14px; font-weight: 600; }}
QPushButton#PlayButton:hover {{ background: {c['accent_hover']}; }}
QToolTip {{ background: {c['card']}; color: {c['text']}; border: 1px solid {c['border']}; padding: 4px; }}
#BookNav {{ background: {c['sidebar']}; border-right: 1px solid {c['border']}; }}
#BookToc {{ background: transparent; border-left: 1px solid {c['border']}; }}
#BookReader {{ background: {c['bg']}; border: none; }}
#Crumbs {{ color: {c['muted']}; font-size: 12px; }}
QPushButton#PageNav {{ text-align: left; padding: 10px 14px; border-radius: 10px; }}
QPushButton#PageNav:hover {{ border: 1px solid {c['accent']}; }}
QTreeWidget {{ background: transparent; border: none; outline: none; }}
QTreeWidget::item {{ padding: 5px 2px; border-radius: 6px; }}
QTreeWidget::item:hover {{ background: {c['hover']}; }}
QTreeWidget::item:selected {{ background: {c['selected']}; color: {c['text']}; }}
""" + c.get("extra", "")

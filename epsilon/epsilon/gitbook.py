"""Книги в духе GitBook: папка «Книги/<название>/» с SUMMARY.md (вложенное оглавление) и страницами .md.
Формат SUMMARY.md тот же, что у GitBook, — книгу можно открыть и там. Есть экспорт в статический сайт
в цветах текущей темы Epsilon (левое меню, страница, «На этой странице», вперёд / назад)."""
import html as htmlmod
import os
import re
import shutil
from dataclasses import dataclass, field
from pathlib import Path
from urllib.parse import unquote, urlparse

BOOKS_DIR = "Книги"
SUMMARY = "SUMMARY.md"
ITEM_RE = re.compile(r"^(\s*)[*\-+]\s+\[(.+?)\]\((.*?)\)\s*$")
GROUP_RE = re.compile(r"^#{2,3}\s+(.+?)\s*$")
HEADING_RE = re.compile(r"<h([1-4])>(.*?)</h\1>", re.S)


@dataclass
class Node:
    title: str
    path: str = ""          # относительно корня книги; пусто — заголовок группы
    level: int = 0
    children: list = field(default_factory=list)
    parent: "Node" = None

    @property
    def is_group(self):
        return not self.path


def slugify(title):
    s = re.sub(r"[\\/:*?\"<>|#\[\]]+", " ", title).strip().lower()
    s = re.sub(r"\s+", "-", s)
    return s or "страница"


class Book:
    def __init__(self, root):
        self.root = Path(root)

    @property
    def summary_path(self):
        return self.root / SUMMARY

    @property
    def title(self):
        readme = self.root / "README.md"
        if readme.exists():
            for line in readme.read_text("utf-8", errors="replace").splitlines():
                if line.startswith("# "):
                    return line[2:].strip()
        return self.root.name

    # ------------------------------------------------------------ оглавление
    def tree(self):
        """Корневые узлы (с детьми) из SUMMARY.md."""
        roots, stack = [], []
        if not self.summary_path.exists():
            return roots
        for line in self.summary_path.read_text("utf-8", errors="replace").splitlines():
            g = GROUP_RE.match(line)
            if g:
                node = Node(g.group(1), "", 0)
                roots.append(node)
                stack = [node]
                continue
            m = ITEM_RE.match(line)
            if not m:
                continue
            indent = len(m.group(1).replace("\t", "  "))
            level = indent // 2
            node = Node(m.group(2).strip(), unquote(m.group(3).strip()), level)
            # группа — тоже уровень над пунктами, у которых нет отступа
            base = 1 if stack and stack[0].is_group else 0
            while len(stack) > level + base:
                stack.pop()
            if stack:
                node.parent = stack[-1]
                stack[-1].children.append(node)
            else:
                roots.append(node)
            stack.append(node)
        return roots

    def pages(self):
        """Все страницы по порядку чтения (для «вперёд / назад» и экспорта)."""
        out = []

        def walk(nodes):
            for n in nodes:
                if not n.is_group:
                    out.append(n)
                walk(n.children)
        walk(self.tree())
        return out

    def save(self, roots):
        lines = ["# Содержание", ""]

        def walk(nodes, depth):
            for n in nodes:
                if n.is_group:
                    lines.extend(["", f"## {n.title}", ""])
                    walk(n.children, 0)
                else:
                    lines.append(f"{'  ' * depth}* [{n.title}]({n.path.replace(' ', '%20')})")
                    walk(n.children, depth + 1)
        walk(roots, 0)
        self.summary_path.write_text("\n".join(lines).strip() + "\n", "utf-8")

    def find(self, roots, path):
        for n in roots:
            if n.path == path:
                return n
            hit = self.find(n.children, path)
            if hit:
                return hit
        return None

    def add_page(self, title, parent_path=None):
        """Новая страница; parent_path — подстраница (файл кладётся в папку родителя)."""
        roots = self.tree()
        parent = self.find(roots, parent_path) if parent_path else None
        folder = self.root
        if parent is not None and parent.path:
            folder = self.root / Path(parent.path).with_suffix("")
        folder.mkdir(parents=True, exist_ok=True)
        name = slugify(title)
        file = folder / f"{name}.md"
        n = 2
        while file.exists():
            file = folder / f"{name}-{n}.md"
            n += 1
        file.write_text(f"# {title}\n\n", "utf-8")
        rel = file.relative_to(self.root).as_posix()
        node = Node(title, rel, (parent.level + 1) if parent else 0, parent=parent)
        (parent.children if parent else roots).append(node)
        self.save(roots)
        return file

    def remove(self, path):
        """Убирает страницу (с подстраницами) из оглавления; файлы остаются на диске."""
        roots = self.tree()

        def drop(nodes):
            for i, n in enumerate(nodes):
                if n.path == path:
                    del nodes[i]
                    return True
                if drop(n.children):
                    return True
            return False
        if drop(roots):
            self.save(roots)

    def move(self, path, delta):
        """Сдвигает страницу вверх / вниз среди соседей."""
        roots = self.tree()

        def shift(nodes):
            for i, n in enumerate(nodes):
                if n.path == path:
                    j = i + delta
                    if 0 <= j < len(nodes):
                        nodes[i], nodes[j] = nodes[j], nodes[i]
                        return True
                    return False
                if shift(n.children):
                    return True
            return False
        if shift(roots):
            self.save(roots)


def books_root(vault_root):
    return Path(vault_root) / BOOKS_DIR


def list_books(vault_root):
    root = books_root(vault_root)
    if not root.is_dir():
        return []
    return sorted((Book(p) for p in root.iterdir() if (p / SUMMARY).exists()), key=lambda b: b.title.lower())


def create_book(vault_root, name):
    root = books_root(vault_root) / (re.sub(r"[\\/:]+", " ", name).strip() or "Книга")
    n = 2
    base = root
    while root.exists():
        root = base.with_name(f"{base.name} {n}")
        n += 1
    root.mkdir(parents=True)
    (root / "README.md").write_text(f"# {name}\n\nВведение к книге. Страницы добавляются кнопкой «+ Страница» слева.\n", "utf-8")
    book = Book(root)
    book.save([Node("Введение", "README.md")])
    return book


# ------------------------------------------------------------ заголовки и якоря
def anchor_headings(rendered_html):
    """Вставляет якоря в заголовки h1–h4; возвращает (html, [(уровень, текст, якорь)])."""
    toc = []

    def repl(m):
        level, inner = int(m.group(1)), m.group(2)
        text = htmlmod.unescape(re.sub(r"<[^>]+>", "", inner)).strip()
        anchor = f"h{len(toc) + 1}"
        toc.append((level, text, anchor))
        return f'<h{level} id="{anchor}"><a name="{anchor}"></a>{inner}</h{level}>'
    return HEADING_RE.sub(repl, rendered_html), toc


# ------------------------------------------------------------ экспорт сайта
SITE_CSS = """
* {{ box-sizing: border-box; }}
html, body {{ margin: 0; background: {bg}; color: {text}; font: 16px/1.65 -apple-system, BlinkMacSystemFont, "Helvetica Neue", sans-serif; }}
a {{ color: {accent}; text-decoration: none; }} a:hover {{ text-decoration: underline; }}
header {{ position: sticky; top: 0; z-index: 2; height: 58px; display: flex; align-items: center; gap: 12px; padding: 0 24px;
  background: {sidebar}; border-bottom: 1px solid {border}; }}
header .logo {{ font-family: Georgia, serif; font-style: italic; font-size: 26px; color: {accent}; }}
header .title {{ font-family: Georgia, serif; font-size: 19px; }}
.layout {{ display: grid; grid-template-columns: 280px minmax(0, 1fr) 220px; min-height: calc(100vh - 58px); }}
nav.side {{ background: {sidebar}; border-right: 1px solid {border}; padding: 18px 12px; position: sticky; top: 58px;
  height: calc(100vh - 58px); overflow: auto; font-size: 14px; }}
nav.side ul {{ list-style: none; margin: 0; padding-left: 14px; }} nav.side > ul {{ padding-left: 0; }}
nav.side li a {{ display: block; padding: 5px 10px; border-radius: 8px; color: {text}; }}
nav.side li a:hover {{ background: {hover}; text-decoration: none; }}
nav.side li a.current {{ background: {selected}; color: {accent}; font-weight: 600; }}
nav.side .group {{ margin: 18px 10px 6px; color: {muted}; font-size: 11px; font-weight: 700; letter-spacing: 1px; text-transform: uppercase; }}
main {{ padding: 40px 56px 80px; max-width: 860px; width: 100%; justify-self: center; }}
.crumbs {{ color: {muted}; font-size: 13px; margin-bottom: 8px; }}
main h1, main h2 {{ font-family: Georgia, "Times New Roman", serif; font-weight: normal; }}
main h1 {{ font-size: 38px; margin: 0 0 18px; }} main h2 {{ font-size: 27px; margin-top: 38px; border-bottom: 1px solid {border}; padding-bottom: 6px; }}
main img {{ max-width: 100%; border-radius: 10px; }}
code {{ background: {code_bg}; color: {code_inline}; padding: 2px 5px; border-radius: 5px; font: 14px Menlo, Monaco, monospace; }}
pre {{ background: {code_bg}; padding: 14px 16px; border-radius: 10px; overflow: auto; border: 1px solid {border}; }}
pre code {{ background: none; color: inherit; padding: 0; }}
blockquote {{ margin: 12px 0; padding: 8px 16px; border-left: 3px solid {accent}; background: {callout_bg}; color: {muted}; border-radius: 0 8px 8px 0; }}
table {{ border-collapse: collapse; }} th, td {{ border: 1px solid {border}; padding: 6px 10px; }} th {{ background: {code_bg}; }}
.pager {{ display: grid; grid-template-columns: 1fr 1fr; gap: 14px; margin-top: 56px; }}
.pager a {{ display: block; border: 1px solid {border}; border-radius: 12px; padding: 14px 18px; color: {text}; background: {card}; }}
.pager a:hover {{ border-color: {accent}; text-decoration: none; }}
.pager small {{ display: block; color: {muted}; font-size: 12px; }} .pager .next {{ text-align: right; grid-column: 2; }}
aside.toc {{ position: sticky; top: 58px; height: calc(100vh - 58px); overflow: auto; padding: 40px 18px; font-size: 13px; border-left: 1px solid {border}; }}
aside.toc b {{ display: block; color: {muted}; font-size: 11px; letter-spacing: 1px; text-transform: uppercase; margin-bottom: 8px; }}
aside.toc a {{ display: block; color: {muted}; padding: 3px 0; }} aside.toc a.l3 {{ padding-left: 12px; }} aside.toc a:hover {{ color: {accent}; }}
@media (max-width: 1000px) {{ .layout {{ grid-template-columns: 240px minmax(0, 1fr); }} aside.toc {{ display: none; }} }}
@media (max-width: 700px) {{ .layout {{ display: block; }} nav.side {{ position: static; height: auto; }} main {{ padding: 24px 18px 60px; }} }}
"""


def _site_path(rel):
    return str(Path(rel).with_suffix(".html").as_posix())


def export_site(book, out_dir, colors, render, logo="ε"):
    """Сайт в out_dir. render(page_path) → html страницы от Renderer (с file:// ссылками на вложения)."""
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    assets = out / "assets"
    roots = book.tree()
    pages = book.pages()
    by_stem = {Path(p.path).stem.lower(): p for p in pages}
    by_title = {p.title.lower(): p for p in pages}
    css_vars = {k: v for k, v in colors.items() if isinstance(v, str) and v.startswith("#")}
    (out / "style.css").write_text(SITE_CSS.format(**css_vars), "utf-8")
    copied = {}

    def rel_link(from_rel, to_rel):
        return os.path.relpath(_site_path(to_rel), os.path.dirname(_site_path(from_rel)) or ".").replace(os.sep, "/")

    def nav_html(current):
        def walk(nodes):
            items = []
            for n in nodes:
                if n.is_group:
                    items.append(f'<li><div class="group">{htmlmod.escape(n.title)}</div>{walk(n.children)}</li>')
                    continue
                cls = ' class="current"' if n.path == current.path else ""
                items.append(f'<li><a{cls} href="{rel_link(current.path, n.path)}">{htmlmod.escape(n.title)}</a>{walk(n.children)}</li>')
            return f"<ul>{''.join(items)}</ul>" if items else ""
        return walk(roots)

    def fix_links(page, body):
        depth_prefix = os.path.relpath(".", os.path.dirname(_site_path(page.path)) or ".").replace(os.sep, "/")

        def file_url(m):
            attr, url = m.group(1), m.group(2)
            src = Path(unquote(urlparse(url).path))
            if src.suffix.lower() == ".md":
                try:
                    rel = src.resolve().relative_to(book.root.resolve()).as_posix()
                    return f'{attr}="{rel_link(page.path, rel)}"'
                except ValueError:
                    return f'{attr}="#"'
            if not src.exists():
                return f'{attr}="#"'
            if src not in copied:
                assets.mkdir(exist_ok=True)
                target = assets / src.name
                n = 2
                while target.exists():
                    target = assets / f"{src.stem}-{n}{src.suffix}"
                    n += 1
                shutil.copy2(src, target)
                copied[src] = target.name
            return f'{attr}="{depth_prefix}/assets/{copied[src]}"'

        body = re.sub(r'(src|href)="(file://[^"]+)"', file_url, body)

        def note_url(m):
            name = unquote(m.group(1)).split("#")[0].split("|")[0].strip().lower()
            target = by_stem.get(name) or by_title.get(name)
            return f'href="{rel_link(page.path, target.path)}"' if target else 'href="#"'
        body = re.sub(r'href="note:([^"]+)"', note_url, body)
        body = re.sub(r'href="(task|copy|tag|attach|reveal):[^"]*"', 'href="#"', body)
        return body

    for i, page in enumerate(pages):
        src = book.root / page.path
        if not src.exists():
            continue
        raw = render(src)
        body = re.sub(r"^<html><body>|</body></html>$", "", raw.strip())
        body, toc = anchor_headings(fix_links(page, body))
        crumbs, p = [], page.parent
        while p is not None:
            crumbs.insert(0, htmlmod.escape(p.title))
            p = p.parent
        toc_html = "".join(f'<a class="l{lvl}" href="#{a}">{htmlmod.escape(t)}</a>' for lvl, t, a in toc if lvl in (2, 3))
        prev_html = (f'<a class="prev" href="{rel_link(page.path, pages[i - 1].path)}"><small>← Назад</small>{htmlmod.escape(pages[i - 1].title)}</a>'
                     if i > 0 else "<span></span>")
        next_html = (f'<a class="next" href="{rel_link(page.path, pages[i + 1].path)}"><small>Дальше →</small>{htmlmod.escape(pages[i + 1].title)}</a>'
                     if i + 1 < len(pages) else "")
        root_prefix = os.path.relpath(".", os.path.dirname(_site_path(page.path)) or ".").replace(os.sep, "/")
        doc = f"""<!doctype html>
<html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>{htmlmod.escape(page.title)} — {htmlmod.escape(book.title)}</title>
<link rel="stylesheet" href="{root_prefix}/style.css"></head>
<body><header><span class="logo">{logo}</span><span class="title">{htmlmod.escape(book.title)}</span></header>
<div class="layout"><nav class="side">{nav_html(page)}</nav>
<main><div class="crumbs">{" / ".join(crumbs)}</div>{body}
<div class="pager">{prev_html}{next_html}</div></main>
<aside class="toc">{"<b>На этой странице</b>" + toc_html if toc_html else ""}</aside></div></body></html>"""
        target = out / _site_path(page.path)
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(doc, "utf-8")
    if pages:
        first = _site_path(pages[0].path)
        (out / "index.html").write_text(
            f'<!doctype html><meta charset="utf-8"><meta http-equiv="refresh" content="0; url={first}"><a href="{first}">{htmlmod.escape(book.title)}</a>', "utf-8")
    return out

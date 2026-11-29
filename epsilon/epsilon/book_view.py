"""Вкладки «Книги»: список книг и книга в духе GitBook — оглавление слева, страница, «На этой странице» справа."""
from pathlib import Path

from PySide6.QtCore import Qt, QUrl
from PySide6.QtGui import QDesktopServices
from PySide6.QtWidgets import (
    QFileDialog, QFrame, QHBoxLayout, QInputDialog, QLabel, QListWidget, QListWidgetItem, QMessageBox, QPushButton,
    QTreeWidget, QTreeWidgetItem, QVBoxLayout, QWidget,
)

from . import LOGO
from . import gitbook as gb
from .mdrender import Renderer
from .ui import Reader, muted, reveal_in_finder, section


class BooksTab(QWidget):
    kind = "books"
    path = None

    def __init__(self, win):
        super().__init__()
        self.win = win
        lay = QVBoxLayout(self)
        lay.setContentsMargins(36, 28, 36, 24)
        lay.setSpacing(10)
        head = QHBoxLayout()
        title = QLabel("Книги")
        title.setObjectName("Title")
        head.addWidget(title)
        head.addStretch(1)
        new = QPushButton("＋ Новая книга")
        new.setObjectName("Accent")
        new.clicked.connect(self._new)
        head.addWidget(new)
        lay.addLayout(head)
        lay.addWidget(muted("Документация и базы знаний в духе GitBook: оглавление с вложенными страницами, "
                            "навигация вперёд / назад и публикация в статический сайт в цветах текущей темы. "
                            f"Книги лежат в папке «{gb.BOOKS_DIR}» хранилища, оглавление — SUMMARY.md, как в GitBook."))
        self.list = QListWidget()
        self.list.setObjectName("Plain")
        self.list.itemDoubleClicked.connect(lambda it: win.open_book(it.data(Qt.UserRole)))
        lay.addWidget(self.list, 1)
        self.refresh()

    def refresh(self):
        self.list.clear()
        for book in gb.list_books(self.win.vault.root):
            n = len(book.pages())
            item = QListWidgetItem(f"📖  {book.title}    ·    {n} стр.")
            item.setData(Qt.UserRole, str(book.root))
            self.list.addItem(item)
        if not self.list.count():
            item = QListWidgetItem("Книг пока нет — нажмите «＋ Новая книга»")
            item.setFlags(Qt.NoItemFlags)
            self.list.addItem(item)

    def _new(self):
        name, ok = QInputDialog.getText(self, "Новая книга", "Название:")
        if ok and name.strip():
            book = gb.create_book(self.win.vault.root, name.strip())
            self.refresh()
            self.win.refresh_side()
            self.win.open_book(str(book.root))


class BookTab(QWidget):
    kind = "book"

    def __init__(self, win, root):
        super().__init__()
        self.win = win
        self.path = Path(root)
        self.book = gb.Book(self.path)
        self.current = None  # путь страницы относительно книги
        h = QHBoxLayout(self)
        h.setContentsMargins(0, 0, 0, 0)
        h.setSpacing(0)

        # оглавление
        nav = QFrame()
        nav.setObjectName("BookNav")
        nav.setFixedWidth(270)
        nl = QVBoxLayout(nav)
        nl.setContentsMargins(14, 18, 10, 12)
        self.book_title = QLabel()
        self.book_title.setObjectName("CardTitle")
        self.book_title.setWordWrap(True)
        nl.addWidget(self.book_title)
        self.tree = QTreeWidget()
        self.tree.setHeaderHidden(True)
        self.tree.setIndentation(14)
        self.tree.itemClicked.connect(lambda it, _c: it.data(0, Qt.UserRole) and self.show_page(it.data(0, Qt.UserRole)))
        nl.addWidget(self.tree, 1)
        row = QHBoxLayout()
        for text, tip, fn in (("＋", "Новая страница в конце", lambda: self._add(None)),
                              ("⤷", "Подстраница к выбранной", lambda: self._add(self.current)),
                              ("↑", "Выше", lambda: self._move(-1)), ("↓", "Ниже", lambda: self._move(1)),
                              ("✕", "Убрать из оглавления (файл останется)", self._remove)):
            b = QPushButton(text)
            b.setToolTip(tip)
            b.clicked.connect(fn)
            row.addWidget(b)
        nl.addLayout(row)
        h.addWidget(nav)

        # страница
        center = QWidget()
        cl = QVBoxLayout(center)
        cl.setContentsMargins(0, 0, 0, 0)
        bar = QHBoxLayout()
        bar.setContentsMargins(28, 12, 18, 4)
        self.crumbs = QLabel()
        self.crumbs.setObjectName("Crumbs")
        bar.addWidget(self.crumbs, 1)
        edit = QPushButton("✎ Редактировать")
        edit.clicked.connect(self._edit)
        publish = QPushButton("Опубликовать сайт…")
        publish.setObjectName("Accent")
        publish.clicked.connect(self._publish)
        bar.addWidget(edit)
        bar.addWidget(publish)
        cl.addLayout(bar)
        self.reader = Reader()
        self.reader.setObjectName("BookReader")
        self.reader.document().setDocumentMargin(36)
        self.reader.anchorClicked.connect(self._link)
        cl.addWidget(self.reader, 1)
        pager = QHBoxLayout()
        pager.setContentsMargins(28, 6, 28, 16)
        self.prev_btn = QPushButton()
        self.prev_btn.setObjectName("PageNav")
        self.next_btn = QPushButton()
        self.next_btn.setObjectName("PageNav")
        self.prev_btn.clicked.connect(lambda: self._step(-1))
        self.next_btn.clicked.connect(lambda: self._step(1))
        pager.addWidget(self.prev_btn, 1)
        pager.addWidget(self.next_btn, 1)
        cl.addLayout(pager)
        h.addWidget(center, 1)

        # на этой странице
        toc = QFrame()
        toc.setObjectName("BookToc")
        toc.setFixedWidth(210)
        tl = QVBoxLayout(toc)
        tl.setContentsMargins(14, 22, 10, 12)
        tl.addWidget(section("На этой странице"))
        self.toc = QListWidget()
        self.toc.setObjectName("Plain")
        self.toc.itemClicked.connect(lambda it: self.reader.scrollToAnchor(it.data(Qt.UserRole)))
        tl.addWidget(self.toc, 1)
        h.addWidget(toc)
        self.refresh()

    # ------------------------------------------------------------ данные
    def refresh(self):
        self.book_title.setText(self.book.title)
        self.tree.clear()

        def add(nodes, parent):
            for n in nodes:
                item = QTreeWidgetItem([n.title.upper() if n.is_group else n.title])
                item.setData(0, Qt.UserRole, n.path)
                if n.is_group:
                    item.setFlags(Qt.ItemIsEnabled)
                (parent.addChild(item) if parent else self.tree.addTopLevelItem(item))
                add(n.children, item)
        add(self.book.tree(), None)
        self.tree.expandAll()
        pages = [p.path for p in self.book.pages()]
        if self.current not in pages:
            self.current = pages[0] if pages else None
        self.show_page(self.current)

    def _page_node(self, path):
        return next((p for p in self.book.pages() if p.path == path), None)

    def show_page(self, path):
        self.current = path
        pages = self.book.pages()
        node = self._page_node(path)
        self.toc.clear()
        if node is None:
            self.reader.set_html("<p>В книге пока нет страниц.</p>")
            self.crumbs.setText("")
            self.prev_btn.hide()
            self.next_btn.hide()
            return
        file = self.book.root / node.path
        text = file.read_text("utf-8", errors="replace") if file.exists() else f"# {node.title}\n\n*Файл {node.path} не найден.*"
        c = self.win.colors
        r = Renderer(c, self.win.vault.resolve, code_style=c.get("code_style", "default"), base_dir=file.parent, thumbs=self.win.thumbs)
        html, headings = gb.anchor_headings(r.render(text))
        self.renderer = r
        self.reader.document().setDefaultStyleSheet(r.stylesheet(self.win.settings.get("font_size", 14) + 1))
        self.reader.set_html(html)
        for level, title, anchor in headings:
            if level in (2, 3):
                item = QListWidgetItem(("    " if level == 3 else "") + title)
                item.setData(Qt.UserRole, anchor)
                self.toc.addItem(item)
        crumbs, p = [], node.parent
        while p is not None:
            crumbs.insert(0, p.title)
            p = p.parent
        self.crumbs.setText(" / ".join(crumbs + [node.title]))
        i = next(k for k, p in enumerate(pages) if p.path == path)
        for btn, j, label in ((self.prev_btn, i - 1, "← Назад"), (self.next_btn, i + 1, "Дальше →")):
            btn.setVisible(0 <= j < len(pages))
            if 0 <= j < len(pages):
                btn.setText(f"{label}\n{pages[j].title}")
        self._select_in_tree(path)

    def _select_in_tree(self, path):
        it = self.tree.invisibleRootItem()
        stack = [it.child(i) for i in range(it.childCount())]
        while stack:
            item = stack.pop()
            if item.data(0, Qt.UserRole) == path:
                self.tree.setCurrentItem(item)
                return
            stack.extend(item.child(i) for i in range(item.childCount()))

    def _step(self, d):
        pages = self.book.pages()
        i = next((k for k, p in enumerate(pages) if p.path == self.current), 0) + d
        if 0 <= i < len(pages):
            self.show_page(pages[i].path)

    # ------------------------------------------------------------ действия
    def _add(self, parent):
        title, ok = QInputDialog.getText(self, "Новая страница", "Заголовок:")
        if ok and title.strip():
            file = self.book.add_page(title.strip(), parent)
            self.current = file.relative_to(self.book.root).as_posix()
            self.refresh()
            self.win.refresh_side()

    def _move(self, d):
        if self.current:
            self.book.move(self.current, d)
            self.refresh()

    def _remove(self):
        if self.current and QMessageBox.question(self, "Убрать страницу", "Убрать страницу и её подстраницы из оглавления? "
                                                 "Файлы останутся в хранилище.") == QMessageBox.Yes:
            self.book.remove(self.current)
            self.current = None
            self.refresh()

    def _edit(self):
        if self.current:
            self.win.open_note(self.book.root / self.current)

    def _link(self, url: QUrl):
        s = url.toString()
        if s.startswith("#"):
            self.reader.scrollToAnchor(s[1:])
            return
        target = None
        if url.scheme() == "note":
            target = self.win.vault.resolve(QUrl.fromPercentEncoding(s[5:].encode()).split("#")[0].split("|")[0])
        elif url.isLocalFile() or url.scheme() == "":
            target = Path(url.toLocalFile()) if url.isLocalFile() else (self.book.root / Path(self.current or "").parent
                                                                       / QUrl.fromPercentEncoding(s.encode()))
        elif url.scheme() in ("http", "https", "mailto"):
            QDesktopServices.openUrl(url)
            return
        if target is None:
            return
        target = Path(target)
        try:
            rel = target.resolve().relative_to(self.book.root.resolve()).as_posix()
        except ValueError:
            rel = None
        if rel and self._page_node(rel):
            self.show_page(rel)
        elif target.suffix == ".md" and target.exists():
            self.win.open_note(target)
        elif target.exists():
            self.win.open_attachment(target)

    def _publish(self):
        out = QFileDialog.getExistingDirectory(self, "Куда сохранить сайт")
        if not out:
            return
        site = Path(out) / gb.slugify(self.book.title)
        c = self.win.colors

        def render(page):
            r = Renderer(c, self.win.vault.resolve, code_style=c.get("code_style", "default"), base_dir=page.parent)
            return r.render(page.read_text("utf-8", errors="replace"))
        gb.export_site(self.book, site, c, render, logo=LOGO)
        self.win.status.showMessage(f"Сайт книги сохранён: {site}", 8000)
        QDesktopServices.openUrl(QUrl.fromLocalFile(str(site / "index.html")))
        reveal_in_finder(site)

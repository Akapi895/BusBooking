"""Render the repository's Markdown links and anchors without editing the source files."""
import posixpath
import re
from pathlib import Path
from urllib.parse import urlsplit

from mkdocs.structure.files import File

DOCS = "docs-improvement"
ROOT = Path(__file__).resolve().parent.parent
EXTRA = ("load-tests/README.md", "load-tests/TEST-PLAN.md", "load-tests/RESULTS.md",
         "load-tests/comparison/README.md", "load-tests/sql/README.md", "src/test/README.md")


def github_slug(title, separator):
    # GitHub keeps Vietnamese letters and consecutive hyphens in existing links.
    return re.sub(r"[^\w -]", "", title.lower()).replace(" ", separator)


def on_config(config):
    config.mdx_configs["toc"]["slugify"] = github_slug


def on_files(files, config):
    for path in EXTRA:
        files.append(File.generated(config, path, abs_src_path=str(ROOT / path)))


def on_page_markdown(markdown, page, config, files):
    uri = page.file.src_uri
    source = uri if uri in EXTRA else posixpath.join(DOCS, uri)

    def resolve(match):
        url = match[1]
        parsed = urlsplit(url)
        path = parsed.path
        if not path or parsed.scheme or parsed.netloc:
            return match[0]
        target = posixpath.normpath(posixpath.join(posixpath.dirname(source), path))
        local = target.removeprefix(DOCS + "/")
        if path.endswith("/"):
            local += "/README.md"
        if files.get_file_from_path(local):
            link = posixpath.relpath(local, posixpath.dirname(uri))
        else:
            kind = "tree" if path.endswith("/") else "blob"
            link = f"{config.repo_url}/{kind}/dev/{target}"
        return "](" + link + url[len(path):] + ")"

    # Let Markdown render tables and links inside GitHub's expandable sections.
    markdown = markdown.replace("<details>", '<details markdown="1">')
    return re.sub(r"\]\(([^()\s]+)\)", resolve, markdown)

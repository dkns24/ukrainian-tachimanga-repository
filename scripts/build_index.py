"""Build this repository's extension index (index.pb + index.json + index.html).

It combines:
  * every Keiyoushi extension whose sources are all English or Ukrainian
    (the APK/JAR links keep pointing at Keiyoushi's own releases), and
  * the extensions built from this repository's `extensions/` folder.

Usage:
  python build_index.py --keiyoushi-index keiyoushi-index.json \
      --own-builds <dir with keiyoushi-source-info.json files> \
      --own-urls own-urls.json --icon-base <url> --out <dir>

`index_pb2` (Keiyoushi's generated protobuf bindings) must be importable.
"""

import argparse
import gzip
import html
import json
from pathlib import Path

import index_pb2
from google.protobuf import json_format

LANGUAGES = {"en", "uk"}

# Big multi-language extensions kept anyway for their English (and Ukrainian) sources.
# Only their English/Ukrainian sources are listed in the index.
MULTILANGUAGE_ALLOWLIST = {
    "eu.kanade.tachiyomi.extension.all.mangadex",
    "eu.kanade.tachiyomi.extension.all.webtoons",
    "eu.kanade.tachiyomi.extension.all.mangaplus",
    "eu.kanade.tachiyomi.extension.all.tappytoon",
    "eu.kanade.tachiyomi.extension.all.comikey",
    "eu.kanade.tachiyomi.extension.all.globalcomix",
    "eu.kanade.tachiyomi.extension.all.pixiv",
}

REPO_NAME = "Manga UA + EN"
BADGE = "UA"
# Most extensions here are signed by Keiyoushi, so their key is the repository key.
KEIYOUSHI_SIGNING_KEY = "9add655a78e96c4ec7a53ef89dccb557cb5d767489fac5e785d671a5a75d4da2"


def wanted(ext) -> bool:
    # Extensions whose every source is English or Ukrainian, plus the allowlisted multi-language ones.
    if ext.packageName in MULTILANGUAGE_ALLOWLIST:
        return any(source.language in LANGUAGES for source in ext.sources)
    return bool(ext.sources) and all(source.language in LANGUAGES for source in ext.sources)


def keep_wanted_sources(ext) -> None:
    kept = [source for source in ext.sources if source.language in LANGUAGES]
    del ext.sources[:]
    ext.sources.extend(kept)


def relabel(ext) -> None:
    # "Mixed" sites (mostly safe, some 18+ titles) are hidden by readers that hide 18+
    # sources, which hides almost every Ukrainian site. Show them as safe here; fully
    # 18+ extensions keep their NSFW label.
    if ext.contentWarning == index_pb2.CONTENT_WARNING_MIXED:
        ext.contentWarning = index_pb2.CONTENT_WARNING_SAFE


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--keiyoushi-index", required=True)
    parser.add_argument("--own-builds", required=True)
    parser.add_argument("--own-urls", required=True)
    parser.add_argument("--icon-base", required=True)
    parser.add_argument("--out", required=True)
    args = parser.parse_args()

    with open(args.keiyoushi_index, encoding="utf-8") as f:
        upstream = json_format.Parse(f.read(), index_pb2.Index(), ignore_unknown_fields=True)

    extensions = {}
    for ext in upstream.extensionList.extensions:
        if wanted(ext):
            copy = index_pb2.Extension()
            copy.CopyFrom(ext)
            relabel(copy)
            keep_wanted_sources(copy)
            extensions[copy.packageName] = copy

    with open(args.own_urls, encoding="utf-8") as f:
        own_urls = json.load(f)

    own_count = 0
    for info_file in sorted(Path(args.own_builds).glob("**/keiyoushi-source-info.json")):
        info = json.loads(info_file.read_text(encoding="utf-8"))
        package = info["packageName"]
        urls = own_urls[package]
        ext = index_pb2.Extension(
            name=info["name"],
            packageName=package,
            resources=index_pb2.Resources(
                apkUrl=urls["apk"],
                jarUrl=urls["jar"],
                iconUrl=f"{args.icon_base}/{info['module'].replace('.', '/')}/res/mipmap-xxxhdpi/ic_launcher.png",
            ),
            extensionLib=info["extensionLib"],
            versionCode=int(info["versionCode"]),
            versionName=info["versionName"],
            contentWarning=info["contentWarning"],
            sources=[
                index_pb2.Source(
                    id=int(source["id"]),
                    name=source["name"],
                    language=source["lang"],
                    homeUrl=source["baseUrl"],
                    mirrorUrls=source.get("mirrorUrls", []),
                )
                for source in info["sources"]
            ],
        )
        relabel(ext)
        extensions[package] = ext  # our build wins over an upstream one with the same package
        own_count += 1

    final = [extensions[key] for key in sorted(extensions)]
    index = index_pb2.Index(
        name=REPO_NAME,
        badgeLabel=BADGE,
        signingKey=KEIYOUSHI_SIGNING_KEY,
        contact=index_pb2.Contact(website=upstream.contact.website or "https://keiyoushi.github.io"),
        extensionList=index_pb2.ExtensionList(extensions=final),
    )

    out = Path(args.out)
    out.mkdir(parents=True, exist_ok=True)
    (out / "index.json").write_text(
        json_format.MessageToJson(index, preserving_proto_field_name=True), encoding="utf-8"
    )
    (out / "index.pb").write_bytes(gzip.compress(index.SerializeToString(deterministic=True), mtime=0))

    lines = ['<!DOCTYPE html>\n<html>\n<head>\n<meta charset="UTF-8">\n<title>Manga UA + EN</title>\n</head>\n<body>\n<pre>\n']
    for ext in final:
        langs = ",".join(sorted({s.language for s in ext.sources}))
        lines.append(f'<a href="{html.escape(ext.resources.apkUrl)}">{html.escape(ext.name)}</a> [{langs}]\n')
    lines.append("</pre>\n</body>\n</html>\n")
    (out / "index.html").write_text("".join(lines), encoding="utf-8")

    uk = sum(1 for e in final if any(s.language == "uk" for s in e.sources))
    print(f"Index: {len(final)} extensions ({uk} with Ukrainian sources, {own_count} built here)")


if __name__ == "__main__":
    main()

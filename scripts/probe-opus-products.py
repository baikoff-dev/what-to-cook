"""Ручная проверка OPUS-MT. Только GET локального API; записи в БД нет.

Запускается отдельным Python-окружением, не входит в зависимости Java-приложения.
Сохраняет диагностический отчёт, а не пригодные к импорту переводы.
"""

import argparse
import importlib.metadata
import json
import os
from pathlib import Path
import re
import time
from urllib.parse import urlencode, urlsplit
from urllib.request import HTTPRedirectHandler, build_opener

MODEL = "Helsinki-NLP/opus-mt-en-ru"
REVISION = "bb09c99d180016eac6819df3dae68edb1690fdee"
SAMPLE_IDS = [*range(1, 17), 636, *range(1356, 1379)]
SAMPLE_QUERIES = [
    "Beets raw", "Rice white long-grain parboiled enriched dry",
    "Beef loin tenderloin steak boneless grilled", "Milk reduced fat 2%",
    "Chicken breast meat only raw", "Pork loin raw", "Fish salmon raw",
    "Nuts almonds", "Fish tuna canned drained solids", "Yogurt plain low fat",
]
NUMBERS = re.compile(r"\d+(?:[.,]\d+)?")


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def local_base_url(value):
    uri = urlsplit(value)
    if (uri.scheme != "http" or uri.hostname not in {"127.0.0.1", "localhost", "::1"}
            or uri.username or uri.password or uri.query or uri.fragment or uri.path not in {"", "/"}):
        raise ValueError("API должен быть локальным HTTP-адресом без пароля и параметров")
    return value.rstrip("/")


def get_json(base_url, path):
    with build_opener(NoRedirect()).open(base_url + path, timeout=10) as response:
        data = response.read(1_000_001)
    if len(data) > 1_000_000:
        raise ValueError("Слишком большой ответ локального API")
    return json.loads(data)


def sample(base_url):
    products = {}
    for product_id in SAMPLE_IDS:
        product = get_json(base_url, f"/api/products/{product_id}")
        products[product["id"]] = product
    for query in SAMPLE_QUERIES:
        page = get_json(base_url, "/api/products?" + urlencode({"query": query, "size": 1}))
        if not page["items"]:
            raise ValueError(f"Нет продукта для контрольного запроса: {query}")
        product = page["items"][0]
        products[product["id"]] = product
    return [{"id": p["id"], "originalName": p["originalName"],
             "originalCategory": p.get("originalCategory", p.get("category")),
             "externalId": p["source"]["externalId"], "sourceVersion": p["source"]["version"]}
            for p in products.values()]


def number_tokens(value):
    return sorted(token.replace(",", ".") for token in NUMBERS.findall(value))


def flags(original, translated):
    warnings = []
    if not re.search("[А-Яа-яЁё]", translated):
        warnings.append("Нет русского текста")
    if number_tokens(original) != number_tokens(translated):
        warnings.append("Изменены или потеряны числа")
    return warnings


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--api", default="http://127.0.0.1:8080")
    parser.add_argument("--offline", action="store_true", help="Использовать только уже скачанную модель")
    parser.add_argument("--threads", type=int, default=4, choices=range(1, 9))
    args = parser.parse_args()
    base_url = local_base_url(args.api)
    project = Path(__file__).resolve().parent.parent
    cache = project / "data/product-imports/tools/hf-cache"
    output = project / "target/opus-mt-probe"
    output.mkdir(parents=True, exist_ok=True)
    os.environ["HF_HUB_DISABLE_TELEMETRY"] = "1"
    os.environ["DO_NOT_TRACK"] = "1"
    os.environ["HF_HUB_DISABLE_SYMLINKS_WARNING"] = "1"
    os.environ["HF_HOME"] = str(cache.parent / "hf-home")
    products = sample(base_url)
    print(f"Прочитано {len(products)} продуктов. В модель передаются только описания, не КБЖУ.", flush=True)

    import torch
    from huggingface_hub import snapshot_download
    from transformers import MarianMTModel, MarianTokenizer

    torch.set_num_threads(args.threads)
    torch.set_num_interop_threads(1)
    torch.manual_seed(42)
    started = time.monotonic()
    print("Загрузка официальной модели с закреплённой ревизией; только PyTorch-веса и токенизатор.", flush=True)
    snapshot = snapshot_download(MODEL, revision=REVISION, cache_dir=str(cache), token=False,
                                 local_files_only=args.offline,
                                 allow_patterns=["config.json", "generation_config.json", "pytorch_model.bin",
                                                 "source.spm", "target.spm", "tokenizer_config.json", "vocab.json", "README.md"])
    # Явные библиотечные классы, локальные файлы и ограниченная загрузка весов:
    # код из репозитория модели не исполняется, используется установленная PyTorch >= 2.6.
    tokenizer = MarianTokenizer.from_pretrained(snapshot, local_files_only=True)
    model = MarianMTModel.from_pretrained(snapshot, local_files_only=True, use_safetensors=False,
                                         weights_only=True, attn_implementation="eager").to("cpu").eval()
    loaded_seconds = time.monotonic() - started

    def translate(texts):
        encoded = tokenizer(texts, return_tensors="pt", padding=True, truncation=False)
        if encoded["input_ids"].shape[1] > 512:
            raise ValueError("Контрольное название длиннее контекста модели; обрезка запрещена")
        with torch.inference_mode():
            generated = model.generate(**encoded, max_new_tokens=256, num_beams=4, do_sample=False,
                                       renormalize_logits=True)
        if any(len(row) >= 257 and row[-1].item() != tokenizer.eos_token_id for row in generated):
            raise ValueError("Ответ модели обрезан; отчёт не завершён")
        return tokenizer.batch_decode(generated, skip_special_tokens=True)

    inference_started = time.monotonic()
    results = []
    for offset in range(0, len(products), 8):
        batch = products[offset:offset + 8]
        translated = translate([p["originalName"] for p in batch])
        for product, name_ru in zip(batch, translated, strict=True):
            results.append({**product, "nameRu": name_ru, "warnings": flags(product["originalName"], name_ru)})
        print(f"Переведено для проверки: {len(results)}/{len(products)}", flush=True)

    categories = sorted({p["originalCategory"] for p in products if p["originalCategory"]})
    category_results = []
    for offset in range(0, len(categories), 8):
        batch = categories[offset:offset + 8]
        category_results.extend({"originalCategory": en, "categoryRu": ru}
                                for en, ru in zip(batch, translate(batch), strict=True))
    inference_seconds = time.monotonic() - inference_started
    report = {"model": MODEL, "revision": REVISION, "databaseWritten": False,
              "evaluation": "Требует ручной проверки смысла; не одобрено для массового импорта",
              "cpuThreads": args.threads, "numBeams": 4, "loadSeconds": round(loaded_seconds, 2),
              "inferenceSeconds": round(inference_seconds, 2),
              "packages": {name: importlib.metadata.version(name) for name in
                           ["torch", "transformers", "sentencepiece", "sacremoses", "huggingface-hub"]},
              "products": results, "categories": category_results}
    (output / "report.json").write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding="utf-8")
    rows = ["# Пробный перевод OPUS-MT", "", report["evaluation"], "", "Рабочая база не изменялась.", "",
            f"Модель: `{MODEL}`, ревизия `{REVISION}`.",
            f"Названий: {len(results)}. Время перевода, включая категории: {inference_seconds:.1f} с.", "",
            "| ID | Исходное название | Перевод | Автоматические предупреждения |",
            "| --- | --- | --- | --- |"]
    for item in results:
        values = [str(item["id"]), item["originalName"], item["nameRu"], "; ".join(item["warnings"]) or "—"]
        rows.append("| " + " | ".join(value.replace("|", "\\|").replace("\n", " ") for value in values) + " |")
    rows += ["", "## Категории", "", "| Оригинал | Перевод |", "| --- | --- |"]
    rows.extend(f"| {item['originalCategory']} | {item['categoryRu']} |" for item in category_results)
    (output / "report.md").write_text("\n".join(rows) + "\n", encoding="utf-8")
    print(f"Отчёт: {output / 'report.md'}. Время перевода: {inference_seconds:.1f} с. В базу ничего не записано.", flush=True)


if __name__ == "__main__":
    main()

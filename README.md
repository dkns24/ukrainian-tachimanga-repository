# Manga UA + EN — репозиторій розширень для Tachimanga / Mihon

Особистий репозиторій розширень з усіма джерелами англійською та українською мовами.

## Як додати в Tachimanga

1. Browse → Extensions → налаштування → **Extension Repos** → **+**
2. Вставте адресу:

   ```
   https://github.com/dkns24/ukrainian-tachimanga-repository/raw/repo/index.pb
   ```

3. Оновіть список розширень і встановіть потрібні.

Якщо у вас уже додано Keiyoushi, видаліть його. Інакше ті самі розширення будуть у двох репозиторіях одночасно.

## Що всередині

- **Усі розширення [Keiyoushi](https://github.com/keiyoushi/extensions-source), у яких є лише англійські або українські джерела** (≈490). З багатомовних включені лише найбільші англійські: MangaDex, Webtoons.com, MANGA Plus, Tappytoon, Comikey, GlobalComix, Pixiv (список `MULTILANGUAGE_ALLOWLIST` у `scripts/build_index.py`). Файли завантажуються безпосередньо з релізів Keiyoushi. Список оновлюється автоматично щодня.
- **Українські**: Zenko, Honey Manga, MANGA/in/UA, Mangarama, Faust, DGManga, ComixTopia.
- **Картопелька** (kartopelka.fun) — розширення написане тут, у `extensions/uk/kartopelka`. Кожен випуск коміксу — окремий розділ з однією сторінкою.

Розширення, які Keiyoushi позначає як «змішаний контент» (сайт переважно звичайний, але є окремі тайтли 18+), тут позначені як звичайні, щоб Tachimanga їх не ховала. Повністю 18+ розширення лишаються з позначкою NSFW.

## Як це працює

GitHub Actions (`.github/workflows/build.yml`) щодня та після кожної зміни:

1. збирає розширення з папки `extensions/` за допомогою системи збірки Keiyoushi і викладає APK/JAR у Releases;
2. бере актуальний каталог Keiyoushi, відбирає з нього лише англійські й українські розширення;
3. публікує `index.pb` (формат Mihon 0.20+, який читає Tachimanga) у гілку `repo`.

Щоб опублікувати зміни у власному розширенні, збільште `versionCode` у його `build.gradle.kts`.

### Підпис (необов'язково)

Без секретів розширення підписуються тимчасовим ключем. Для постійного ключа додайте в Settings → Secrets → Actions: `SIGNING_KEY` (keystore у base64), `ALIAS`, `KEY_STORE_PASSWORD`, `KEY_PASSWORD`.

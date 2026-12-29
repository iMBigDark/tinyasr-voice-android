# TinyASR Voice (Android)

اپلیکیشن نیتیو و خیلی سبک اندروید برای تایپ صوتی **انگلیسی (`EN`)** و **فارسی (`FA`)** با مدل آفلاین [dkaraush/tinyasr](https://github.com/dkaraush/tinyasr) و یک **کپسول شناور مینیمال** روی همه‌ی برنامه‌ها.

- **Pure Java + Android XML/Views** (بدون Flutter، بدون Compose، بدون Python)
- **هسته‌ی بومی Rust + JNI** با بهینه‌سازی ARM NEON برای `arm64-v8a`
- **کپسول شناور کوچک و قابل جابه‌جایی**: دکمه میکروفون، دکمه تغییر زبان آنی (`EN` / `FA`)، دکمه `LIVE` / `END` و جمع‌شدن به یک حباب کوچک (`−` / نگه‌داشتن برای باز شدن)
- **تایپ زنده و دقیق** از طریق `AccessibilityService` (`ACTION_SET_TEXT`) بدون نیاز به تغییر کیبورد اصلی

## بیلد کم‌حجم با GitHub Actions (~40–50 MB کل اینترنت)

1. این پوشه را روی یک مخزن (Repo) جدید در GitHub آپلود/پوش کن:
   ```bash
   cd /home/bigdark/.gemini/antigravity/scratch/tinyasr-android
   git init && git add . && git commit -m "Initial TinyASR Voice Android app"
   git branch -M main
   git remote add origin https://github.com/<USERNAME>/<REPO>.git
   git push -u origin main
   ```
2. در GitHub وارد تب **Actions** شو؛ بیلد **`Build Android APK`** خودکار اجرا می‌شود (~۲ تا ۳ دقیقه).
   - حالت پیش‌فرض: APK سبک (**~4 MB**) که مدل `en-fa` را یک‌بار داخل خود گوشی با بررسی SHA-256 دانلود می‌کند.
   - اگر می‌خواهی مدل داخل خود APK باشد (**~38–40 MB**، کاملاً آفلاین بدون نیاز به دانلود روی گوشی): روی **Run workflow** بزن و گزینه **`bundle_models`** را تیک بزن.
3. پس از پایان بیلد، از بخش **Artifacts** فایل **`tinyasr-voice-arm64-apk`** را دانلود و روی گوشی نصب کن.

## راه‌اندازی روی گوشی

1. اپ **TinyASR Voice** را باز کن.
2. روی **Prepare / Download Model** بزن (یک‌بار، ~32 MB اگر داخل APK نباشد).
3. مجوزها را فعال کن:
   - **Microphone**
   - **Display over other apps**
   - **Accessibility typing → TinyASR Voice Typing**
4. روی **Show Floating Capsule** بزن. حالا داخل هر برنامه (تلگرام، واتساپ، مرورگر و...) روی تکست‌باکس بزن و با کپسول شناور تایپ کن!

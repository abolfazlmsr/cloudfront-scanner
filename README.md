# CloudFront Scanner — اسکنر CloudFront

اپ اندروید بومی (Kotlin + Jetpack Compose Material3) برای پیدا کردن IPهای
قابل استفاده CloudFront در دو مرحله صادقانه. فارسی/انگلیسی، RTL/LTR،
تم تیره/روشن/سیستم، حداقل اندروید 8 (API 26)، خروجی arm64-v8a.

A native Android app (Kotlin + Jetpack Compose Material3) that finds usable
CloudFront IPs in two honest stages. Persian/English, RTL/LTR, dark/light/
system themes, minSdk 26, arm64-v8a.

## مرحله اول — کاندید، نه «تمیز نهایی»

- منبع رنج فقط `service=CLOUDFRONT` از
  `https://ip-ranges.amazonaws.com/ip-ranges.json` است؛ رنج‌های AMAZON و
  CLOUDFRONT_ORIGIN_FACING و Route53 وارد اسکن نمی‌شوند.
- snapshot داخل اپ با syncToken و تاریخ؛ به‌روزرسانی دستی/خودکار با ETag،
  اعتبارسنجی کامل و rollback به نسخه قبلی در صورت خرابی.
- انتخاب جداگانه هر CIDR، فیلتر GLOBAL/منطقه‌ای/IPv4/IPv6، نمونه‌برداری
  طبقه‌ای با seed و سقف هر رنج، حذف تکراری و هم‌پوشان، ورود دستی
  IP/CIDR/فایل با سقف حافظه. هیچ رنجی کامل باز نمی‌شود.
- دامنه پیش‌فرض `d7uri8nf7uskq.cloudfront.net` و مسیر
  `/tools/list-cloudfront-ips`؛ `cloudfront.net` به‌تنهایی معتبر نیست.
  SNI و Host یکی‌اند، گواهی کامل اعتبارسنجی می‌شود (TLS ناامن نداریم)،
  ALPN شامل h2 و http/1.1 است و درخواست سبک با Range فرستاده می‌شود.
- زمان TCP/TLS/TTFB، وضعیت HTTP و هدرهای X-Amz-Cf-Pop/Id و Via و Server و
  X-Cache ثبت می‌شود. پورت باز به‌تنهایی سالم نیست و هر پاسخ HTTP موفق
  حساب نمی‌شود: بدون هدرهای CloudFront رد می‌شود.
- درجه A پاسخ موفق، B ریدایرکت، C پاسخ 403/مشابه با هدر CloudFront
  (فقط کاندید مرحله دوم) و بقیه ردشده با دلیل دقیق.

## مرحله دوم — اثبات با کانفیگ خودت

- کانفیگ VLESS/Trojan روی WebSocket/TLS وارد می‌شود؛ فقط IP عوض می‌شود و
  SNI/Host/path/UUID یا رمز حفظ می‌شوند و هرگز در لاگ نمی‌آیند.
- اتصال واقعی WebSocket و رفت‌وبرگشت واقعی داخل تونل VLESS/Trojan تا یک
  مقصد HTTP سبک (204) سنجیده می‌شود؛ حداقل ۳ تکرار با آمار
  موفقیت/تأخیر میانه/نوسان/اتلاف.
- محدودیت صادقانه: هسته Xray داخل اپ تعبیه نشده است. اگر فقط ارتقای
  WebSocket موفق شود و تونل جواب ندهد، همان‌طور گزارش می‌شود و «ثابت‌شده»
  حساب نمی‌شود. نتیجه جعلی ساخته نمی‌شود.

## امکانات

- حالت‌های آرام/متوسط/سریع/عمیق با اعداد شفاف، هم‌زمانی تطبیقی،
  timeout جدا برای TCP/TLS/HTTP و سقف کلی، retry در حالت عمیق،
  pause/resume/stop و checkpoint، سرویس پیش‌زمینه با اعلان، تشخیص
  VPN/تغییر شبکه و بررسی سلامت شبکه شاهد قبل از اسکن.
- تاریخچه و نتایج در Room، تنظیمات و checkpoint در DataStore، خروجی
  TXT/CSV/JSON/کانفیگ و QR، مرتب‌سازی و فیلتر، امتیاز شفاف ۰ تا ۱۰۰
  (تأخیر با سرعت انتقال یکی نیست).

## ساخت

```bash
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

APK دیباگ در `app/build/outputs/apk/debug/` ساخته می‌شود. این ریپو کلید
امضای انتشار ندارد؛ بیلد release بدون کلید خودت امضاشده و نهایی نیست و
نباید به‌عنوان نسخه نهایی منتشر شود.

## معماری

- `:core` — منطق خالص و قابل تست: CIDR، نمونه‌برداری، پارسر رنج‌ها،
  درجه‌بندی، کانفیگ، خروجی، کنترل هم‌زمانی تطبیقی.
- `:app` — Compose UI، پروب شبکه (OkHttp با DNS اجباری روی IP کاندید و
  اعتبارسنجی کامل TLS)، Room/DataStore، سرویس پیش‌زمینه.

از پروژه‌های مشابه فقط ایده گرفته شده و کدی کپی نشده است.

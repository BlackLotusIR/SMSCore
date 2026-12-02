package com.smscore.guard

/**
 * The owner's promotional keyword lists (high, medium and low likelihood of spam).
 * V1.8: reclassified by the owner, then reviewed: everyday chat phrases removed or kept LOW,
 * words that real service messages use are MEDIUM (hidden with a notification).
 * Used twice: as the optional Guard rule templates, and as signals for [SpamScorer].
 * Matching is done on [TextNormalizer] output, so Persian/Latin digits, Arabic letters
 * and ZWNJ differences do not matter.
 */
object SpamKeywords {
    val HIGH = listOf(
        "بلک فرایدی",
        "بلکفرایدی",
        "کد تخفیف",
        "تخفیف ویژه",
        "تخفیف استثنایی",
        "تخفیفات",
        "تخفیف بیشتر",
        "بزرگترین حراج",
        "حراج سال",
        "خرید با تخفیف",
        "فرصت خرید اقتصادی",
        "کف خرید",
        "حداقل سبد",
        "اعتبار خرید آنی",
        "مشاوره ارسال عدد",
        "برنده شدن جایزه",
        "امتیاز برای جایزه",
        "درصد تخفیف",
        "وارد سایت شو",
        "حداقل خرید",
        "ارسال رایگان",
        "فقط تا امشب",
        "تا پایان امشب",
        "روی لینک زیر بزن",
        "فرصت خرید",
        "خرید بالای",
        "فیش حج",
        "وام فوری",
        "بدون ضامن",
    )
    val MEDIUM = listOf(
        "تخفیف",
        "حراج",
        "OFF",
        "اولین خرید",
        "فقط امروز",
        "قسطه",
        "جایزه",
        "اعتبار خرید",
        "فعالسازی اعتبار",
        "اعتبار هدیه",
        "اینترنت رایگان",
        "تحویل فوری",
        "حج تمتع",
        "حج عمره",
        "از دست نده",
        "از دست ندی",
    )
    val LOW = listOf(
        "همین حالا",
        "خرید حضوری",
        "خرید آنلاین",
        "سبد خرید",
        "فعالسازی کیف پول",
        "هدیه",
        "آغاز شد",
        "شروع شد",
        "منتظرته",
        "شانست",
    )
}

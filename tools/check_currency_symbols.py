# Lists every currency symbol that each model dictionary can read, and which common ones are missing.
# Usage (from the project folder):
#   python tools/check_currency_symbols.py tools/models_v5_mobile tools/models_v6_small
import sys
import unicodedata

COMMON = {
    "$": "dollar", "£": "pound", "¥": "yen / yuan", "€": "euro", "₹": "Indian rupee", "₨": "rupee sign",
    "¢": "cent", "₽": "Russian ruble", "₺": "Turkish lira", "₪": "Israeli shekel", "₫": "Vietnamese dong",
    "₦": "Nigerian naira", "₴": "Ukrainian hryvnia", "₸": "Kazakh tenge", "₿": "bitcoin", "₼": "Azerbaijani manat",
    "₾": "Georgian lari", "₲": "Paraguayan guarani", "₡": "Costa Rican colon", "₭": "Lao kip", "₮": "Mongolian tugrik",
    "₵": "Ghanaian cedi", "₩": "Korean won", "฿": "Thai baht", "₱": "Philippine peso", "৳": "Bangladeshi taka",
    "﷼": "rial", "៛": "Cambodian riel", "֏": "Armenian dram", "₣": "French franc", "₤": "lira", "₧": "peseta",
    "₥": "mill", "₢": "cruzeiro", "₠": "ECU", "ƒ": "florin", "₳": "austral", "₯": "drachma", "₰": "pfennig",
}


def load(folder):
    with open(folder.rstrip("/\\") + "/dict.txt", encoding="utf-8") as f:
        return {l.rstrip("\n") for l in f if l.rstrip("\n")}


def main():
    if len(sys.argv) < 2:
        sys.exit("Usage: python tools/check_currency_symbols.py <model folder> [<model folder> ...]")
    for folder in sys.argv[1:]:
        chars = load(folder)
        supported = sorted(c for c in chars if len(c) == 1 and unicodedata.category(c) == "Sc")
        print("=" * 60)
        print(folder)
        print(f"Dictionary: {len(chars)} characters")
        print(f"All currency symbols it can read ({len(supported)}): " + " ".join(supported))
        print("\nCommon symbols:")
        for ch, name in COMMON.items():
            print(f"  {ch}  {name:<22} {'YES' if ch in chars else 'no'}")
        print("\nOther things receipts use:")
        for label, text in (("Rs / Rs. as letters", "Rs"), ("RM / INR / USD as letters", "RMINRUSD"), ("minus and percent", "-%"), ("comma, point, colon", ",.:")):
            print(f"  {label:<28} {'YES' if all(c in chars for c in text) else 'no'}")
        print()


if __name__ == "__main__":
    main()

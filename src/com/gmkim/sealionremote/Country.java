package com.gmkim.sealionremote;

/** Country/region preset for the BYD account (server host + locale fields). */
final class Country {
    final String key;
    final String name;
    final String baseUrl;
    final String countryCode;
    final String language;
    final String timeZone;

    private Country(String key, String name, String region, String countryCode,
                    String language, String timeZone) {
        this.key = key;
        this.name = name;
        this.baseUrl = "https://dilinkappoversea-" + region + ".byd.auto";
        this.countryCode = countryCode;
        this.language = language;
        this.timeZone = timeZone;
    }

    static final Country[] ALL = {
            new Country("KR", "한국", "kr", "KR", "ko", "Asia/Seoul"),
            new Country("EU", "유럽", "eu", "NL", "en", "Europe/Amsterdam"),
            new Country("AU", "호주", "au", "AU", "en", "Australia/Sydney"),
            new Country("SA", "사우디", "sa", "SA", "ar", "Asia/Riyadh"),
            new Country("UZ", "우즈베키스탄", "uz", "UZ", "en", "Asia/Tashkent"),
            new Country("NO", "노르웨이", "no", "NO", "en", "Europe/Oslo"),
    };

    static Country byKey(String key) {
        for (Country c : ALL) {
            if (c.key.equals(key)) return c;
        }
        return ALL[0];
    }

    static Country next(String key) {
        for (int i = 0; i < ALL.length; i++) {
            if (ALL[i].key.equals(key)) return ALL[(i + 1) % ALL.length];
        }
        return ALL[0];
    }

    void applyTo(BydApi api) {
        api.baseUrl = baseUrl;
        api.countryCode = countryCode;
        api.language = language;
        api.timeZone = timeZone;
    }
}

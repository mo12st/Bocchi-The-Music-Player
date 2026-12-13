#!/usr/bin/env python3
"""Reports how the Arabic catalogue reads. NOT A GATE - it prints numbers.

Run it before a release or after a translation pass:
    python3 ci/arabic_report.py

It compares every Arabic entry against its English source and counts:

  sentences        entries with four or more Arabic words, which are the only
                   ones where register (Egyptian vs Modern Standard) is a
                   decision. Short labels read the same in both and are skipped.
  egyptian         sentences carrying an Egyptian marker.
  msa              sentences carrying a Modern Standard marker and no Egyptian
                   one. These are the ones to rewrite if the app should read
                   Egyptian.
  broken           placeholders that do not survive translation, and Latin
                   words that are not brand names, units or format names.
  plurals          Arabic must keep six forms where English has two: zero, one,
                   two, a few (3-10), many (11-99), other. That is checked by
                   ci/arabic_audit.py, which does gate, because it is a fact
                   rather than a judgement.

The marker lists below are the whole basis of the egyptian/msa counts, so they
are printed with the numbers: a count from a word list is only as good as the
list. They are deliberately short and unambiguous - words that are equally at
home in both registers (كل, بعض, أو, مثل) are left out, because counting them
made every second string look formal.

Exit status is always 0. If a number here should fail a build, that rule
belongs in ci/arabic_audit.py and nowhere else.

One marker hit is known and deliberate, so a reader of the output does not
have to re-litigate it: wear_os_step_developer carries حول because that is the
Pixel Watch's own Arabic name for the About menu, inside a path the user has to
follow on the watch. Renaming it would send him to a menu that does not exist.
A word list cannot tell a preposition from a proper noun, and the honest fix is
this paragraph, not the string.
"""
import re, sys, xml.etree.ElementTree as ET, collections, json

PAIRS = [
    ("app/src/main/res", "app"),
    ("sharedUi/src/commonMain/composeResources", "sharedUi"),
    ("wearos/src/main/res", "wearos"),
    ("tv/src/main/res", "tv"),
]

# Modern Standard Arabic markers: words and constructions a person does not use
# when talking. Matched on word boundaries, never as substrings - "لكن" inside
# "الكنتور" is how the first version of this counted a filter as formal Arabic.
MSA_WORDS = ["الذي","التي","الذين","ليس","ليست","سوف","يمكنك","يمكنكم","يجب","الرجاء",
             "تم","تمت","يتم","سيتم","هذا","هذه","هؤلاء","لكن","أيضا","أيضاً","كذلك",
             "عندما","خلال","حول","باستخدام","بالفعل","ربما","حيث","بينما","إلا","جميع",
             "جارٍ","استخدم","استخدمت","اسمح","قم","قمنا","اضغط","اختر","أدخل"]

# Egyptian markers: the words and shapes of speech.
EGY_WORDS = ["مش","مفيش","لسه","بتاع","بتاعة","عشان","علشان","دلوقتي","كده","كدا","خالص",
             "أوي","اوي","عايز","عاوز","عايزة","بص","خلاص","زي","جوه","بره","ده","دي",
             "دول","إيه","ايه","فين","ازاي","إزاي","ليه","بقى","بقة","هتعمل","هتفتح",
             "هتشغل","اتفتح","بيشتغل","بنعمل","بتعمل","بتقول","بيقول","هيحصل","محتاج","تحب"]

# A Latin word that is a name, a unit or a format is not a translation miss.
BRAND = {"Bocchi","Spotify","YouTube","Music","Last","Discord","GitHub","WebDAV","SMB",
         "DSD","FLAC","MP3","Wi","Fi","USB","OK","Google","Apple","ListenBrainz",
         "MusicBrainz","LRCLIB","JioSaavn","Dolby","Atmos","Android","Wear","OS","EQ",
         "Hi","Res","ID","URL","IP","API","MPRIS","Linux","Windows","Mac","AAC","Opus",
         "OGG","WAV","AIFF","M4A","ALAC","DCM","PCM","DAC","HDMI","SBC","LDAC","aptX",
         "Lossless","Automix","Replay","Canvas","Crossfade","Premium","HiFi","Gapless",
         "Bit","Perfect","Smart","Mix","Podcast","Sleep","Timer","kbps","JSON","scrobble",
         "Opus","Vorbis","ExoPlayer","Media3","Kotlin","JVM"}

# No space in the flag class: a bare '%' followed by a space and a word
# ("100% on repeat") is prose, not a placeholder, and counting it as one
# flagged a perfectly good string.
PH = re.compile(r'%(?:\d+\$)?[-#+,(]*\d*(?:\.\d+)?[sdfoxegEc]')
PH_KIND = re.compile(r'%(?:\d+\$)?[-#+,(]*\d*(?:\.\d+)?([sdfoxegEc])')
WORD = re.compile(r'[\u0621-\u064A]+')


def boundary(word):
    return re.compile(r'(?<![\u0621-\u064A])' + re.escape(word) + r'(?![\u0621-\u064A])')


MSA = [(w, boundary(w)) for w in MSA_WORDS]
EGY = [(w, boundary(w)) for w in EGY_WORDS]


def load(path):
    out = {}
    try:
        root = ET.parse(path).getroot()
    except Exception:
        return out
    for e in root:
        name = e.get("name")
        if e.tag == "string":
            out[name] = "".join(e.itertext())
        elif e.tag in ("plurals", "string-array"):
            out[name] = " | ".join("".join(i.itertext()) for i in e)
    return out


def report():
    for base, label in PAIRS:
        en = load(f"{base}/values/strings.xml")
        ar = load(f"{base}/values-ar/strings.xml")
        if not ar:
            continue
        sentences = egyptian = msa = neutral = 0
        msa_samples, ph_samples, latin_samples = [], [], []
        for key, text in ar.items():
            source = en.get(key)
            if source is None:
                continue
            # Plurals legitimately repeat the same placeholder six times in
            # Arabic against twice in English, so those are compared as a set;
            # everything else must keep the same conversions in the same number.
            plural = " | " in source and " | " in text
            kinds_en = PH_KIND.findall(source)
            kinds_ar = PH_KIND.findall(text)
            same = set(kinds_en) == set(kinds_ar) if plural else collections.Counter(kinds_en) == collections.Counter(kinds_ar)
            if not same:
                ph_samples.append((key, source[:60], text[:60]))
            # A placeholder with no argument index is a word-order trap as soon
            # as there are two of them: Arabic will not lay them out in English
            # order.
            bare = [p for p in PH.findall(text) if not re.match(r'%\d+\$', p)]
            if len(bare) > 1:
                ph_samples.append((key + " [unindexed placeholders]", source[:60], text[:60]))
            left_over = [w for w in re.findall(r"[A-Za-z]{3,}", text) if w not in BRAND]
            if left_over:
                latin_samples.append((key, text[:70], left_over[:3]))
            if len(WORD.findall(text)) < 4:
                continue
            sentences += 1
            formal = [w for w, rx in MSA if rx.search(text)]
            colloquial = [w for w, rx in EGY if rx.search(text)]
            if colloquial and not formal:
                egyptian += 1
            elif formal and not colloquial:
                msa += 1
                msa_samples.append((key, text[:90], formal[:2]))
            else:
                neutral += 1
        print(f"== {label}: {len(ar)} entries, {sentences} sentences")
        print(f"   egyptian={egyptian}  msa={msa}  neutral={neutral}")
        print(f"   placeholder problems={len(ph_samples)}  latin words left={len(latin_samples)}")
        for key, text, words in msa_samples[:10]:
            print(f"   MSA   {key}: {text}  [{', '.join(words)}]")
        for key, src, text in ph_samples[:8]:
            print(f"   PH    {key}: en={src!r} ar={text!r}")
        for key, text, words in latin_samples[:6]:
            print(f"   LATIN {key}: {text}  [{', '.join(words)}]")
        print()
    print("markers used for egyptian:", " ".join(w for w, _ in EGY))
    print("markers used for msa:", " ".join(w for w, _ in MSA))


if __name__ == "__main__":
    report()

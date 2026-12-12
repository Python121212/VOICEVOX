package dev.voicevox.android.core

/**
 * VVM（音声モデル）とキャラクター / スタイル ID の対応表。
 *
 * 出典: https://github.com/VOICEVOX/voicevox_vvm/blob/main/README.md
 * VOICEVOX CORE 0.17.x / 音声モデル 0.17.1 の内容に対応している。
 *
 * VVM は「キャラクター」ではなく「声のセット」単位で配布されている。
 * 例えば 0.vvm には四国めたん・ずんだもん・春日部つむぎ・雨晴はうの 4 人が入っている。
 */
data class StyleInfo(
    val name: String,
    val styleId: Int,
)

data class CharacterInfo(
    val name: String,
    val styles: List<StyleInfo>,
) {
    /** クレジット表記に使う文字列（利用規約上、音声公開時に必要）。 */
    val credit: String get() = "VOICEVOX:$name"
}

data class VoiceModelInfo(
    val fileName: String,
    val characters: List<CharacterInfo>,
) {
    /** 一覧に出す代表名（収録キャラクター名を連結したもの）。 */
    val title: String get() = characters.joinToString(" / ") { it.name }
}

object VoiceModelCatalog {

    const val VERSION = "0.17.1"

    private const val BASE_URL = "https://github.com/VOICEVOX/voicevox_vvm/releases/download"

    /** 音声モデル 1 件あたりのおおよそのサイズ（進捗表示用）。実サイズは 58〜67 MB。 */
    const val APPROXIMATE_BYTES = 60L * 1024 * 1024

    val models: List<VoiceModelInfo> =
        listOf(
            VoiceModelInfo(
                fileName = "0.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "四国めたん",
                            listOf(
                                StyleInfo("ノーマル", 2),
                                StyleInfo("あまあま", 0),
                                StyleInfo("ツンツン", 6),
                                StyleInfo("セクシー", 4),
                            ),
                        ),
                        CharacterInfo(
                            "ずんだもん",
                            listOf(
                                StyleInfo("ノーマル", 3),
                                StyleInfo("あまあま", 1),
                                StyleInfo("ツンツン", 7),
                                StyleInfo("セクシー", 5),
                            ),
                        ),
                        CharacterInfo(
                            "春日部つむぎ",
                            listOf(
                                StyleInfo("ノーマル", 8),
                            ),
                        ),
                        CharacterInfo(
                            "雨晴はう",
                            listOf(
                                StyleInfo("ノーマル", 10),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "1.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "冥鳴ひまり",
                            listOf(
                                StyleInfo("ノーマル", 14),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "2.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "九州そら",
                            listOf(
                                StyleInfo("ノーマル", 16),
                                StyleInfo("あまあま", 15),
                                StyleInfo("ツンツン", 18),
                                StyleInfo("セクシー", 17),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "3.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "波音リツ",
                            listOf(
                                StyleInfo("ノーマル", 9),
                                StyleInfo("クイーン", 65),
                            ),
                        ),
                        CharacterInfo(
                            "中国うさぎ",
                            listOf(
                                StyleInfo("ノーマル", 61),
                                StyleInfo("おどろき", 62),
                                StyleInfo("こわがり", 63),
                                StyleInfo("へろへろ", 64),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "4.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "玄野武宏",
                            listOf(
                                StyleInfo("ノーマル", 11),
                            ),
                        ),
                        CharacterInfo(
                            "剣崎雌雄",
                            listOf(
                                StyleInfo("ノーマル", 21),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "5.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "四国めたん",
                            listOf(
                                StyleInfo("ささやき", 36),
                                StyleInfo("ヒソヒソ", 37),
                            ),
                        ),
                        CharacterInfo(
                            "ずんだもん",
                            listOf(
                                StyleInfo("ささやき", 22),
                                StyleInfo("ヒソヒソ", 38),
                            ),
                        ),
                        CharacterInfo(
                            "九州そら",
                            listOf(
                                StyleInfo("ささやき", 19),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "6.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "No.7",
                            listOf(
                                StyleInfo("ノーマル", 29),
                                StyleInfo("アナウンス", 30),
                                StyleInfo("読み聞かせ", 31),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "7.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "後鬼",
                            listOf(
                                StyleInfo("人間ver.", 27),
                                StyleInfo("ぬいぐるみver.", 28),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "8.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "WhiteCUL",
                            listOf(
                                StyleInfo("ノーマル", 23),
                                StyleInfo("たのしい", 24),
                                StyleInfo("かなしい", 25),
                                StyleInfo("びえーん", 26),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "9.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "白上虎太郎",
                            listOf(
                                StyleInfo("ふつう", 12),
                                StyleInfo("わーい", 32),
                                StyleInfo("びくびく", 33),
                                StyleInfo("おこ", 34),
                                StyleInfo("びえーん", 35),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "10.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "玄野武宏",
                            listOf(
                                StyleInfo("喜び", 39),
                                StyleInfo("ツンギレ", 40),
                                StyleInfo("悲しみ", 41),
                            ),
                        ),
                        CharacterInfo(
                            "ちび式じい",
                            listOf(
                                StyleInfo("ノーマル", 42),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "11.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "櫻歌ミコ",
                            listOf(
                                StyleInfo("ノーマル", 43),
                                StyleInfo("第二形態", 44),
                                StyleInfo("ロリ", 45),
                            ),
                        ),
                        CharacterInfo(
                            "ナースロボ＿タイプＴ",
                            listOf(
                                StyleInfo("ノーマル", 47),
                                StyleInfo("楽々", 48),
                                StyleInfo("恐怖", 49),
                                StyleInfo("内緒話", 50),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "12.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "†聖騎士 紅桜†",
                            listOf(
                                StyleInfo("ノーマル", 51),
                            ),
                        ),
                        CharacterInfo(
                            "雀松朱司",
                            listOf(
                                StyleInfo("ノーマル", 52),
                            ),
                        ),
                        CharacterInfo(
                            "麒ヶ島宗麟",
                            listOf(
                                StyleInfo("ノーマル", 53),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "13.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "春歌ナナ",
                            listOf(
                                StyleInfo("ノーマル", 54),
                            ),
                        ),
                        CharacterInfo(
                            "猫使アル",
                            listOf(
                                StyleInfo("ノーマル", 55),
                                StyleInfo("おちつき", 56),
                                StyleInfo("うきうき", 57),
                            ),
                        ),
                        CharacterInfo(
                            "猫使ビィ",
                            listOf(
                                StyleInfo("ノーマル", 58),
                                StyleInfo("おちつき", 59),
                                StyleInfo("人見知り", 60),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "14.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "栗田まろん",
                            listOf(
                                StyleInfo("ノーマル", 67),
                            ),
                        ),
                        CharacterInfo(
                            "あいえるたん",
                            listOf(
                                StyleInfo("ノーマル", 68),
                            ),
                        ),
                        CharacterInfo(
                            "満別花丸",
                            listOf(
                                StyleInfo("ノーマル", 69),
                                StyleInfo("元気", 70),
                                StyleInfo("ささやき", 71),
                                StyleInfo("ぶりっ子", 72),
                                StyleInfo("ボーイ", 73),
                            ),
                        ),
                        CharacterInfo(
                            "琴詠ニア",
                            listOf(
                                StyleInfo("ノーマル", 74),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "15.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "ずんだもん",
                            listOf(
                                StyleInfo("ヘロヘロ", 75),
                                StyleInfo("なみだめ", 76),
                            ),
                        ),
                        CharacterInfo(
                            "青山龍星",
                            listOf(
                                StyleInfo("ノーマル", 13),
                                StyleInfo("熱血", 81),
                                StyleInfo("不機嫌", 82),
                                StyleInfo("喜び", 83),
                                StyleInfo("しっとり", 84),
                                StyleInfo("かなしみ", 85),
                                StyleInfo("囁き", 86),
                            ),
                        ),
                        CharacterInfo(
                            "もち子さん",
                            listOf(
                                StyleInfo("ノーマル", 20),
                                StyleInfo("セクシー／あん子", 66),
                                StyleInfo("泣き", 77),
                                StyleInfo("怒り", 78),
                                StyleInfo("喜び", 79),
                                StyleInfo("のんびり", 80),
                            ),
                        ),
                        CharacterInfo(
                            "小夜/SAYO",
                            listOf(
                                StyleInfo("ノーマル", 46),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "16.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "後鬼",
                            listOf(
                                StyleInfo("人間（怒り）ver.", 87),
                                StyleInfo("鬼ver.", 88),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "17.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "Voidoll",
                            listOf(
                                StyleInfo("ノーマル", 89),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "18.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "ぞん子",
                            listOf(
                                StyleInfo("ノーマル", 90),
                                StyleInfo("低血圧", 91),
                                StyleInfo("覚醒", 92),
                                StyleInfo("実況風", 93),
                            ),
                        ),
                        CharacterInfo(
                            "中部つるぎ",
                            listOf(
                                StyleInfo("ノーマル", 94),
                                StyleInfo("怒り", 95),
                                StyleInfo("ヒソヒソ", 96),
                                StyleInfo("おどおど", 97),
                                StyleInfo("絶望と敗北", 98),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "19.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "離途",
                            listOf(
                                StyleInfo("ノーマル", 99),
                                StyleInfo("シリアス", 101),
                            ),
                        ),
                        CharacterInfo(
                            "黒沢冴白",
                            listOf(
                                StyleInfo("ノーマル", 100),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "20.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "ユーレイちゃん",
                            listOf(
                                StyleInfo("ノーマル", 102),
                                StyleInfo("甘々", 103),
                                StyleInfo("哀しみ", 104),
                                StyleInfo("ささやき", 105),
                                StyleInfo("ツクモちゃん", 106),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "21.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "猫使アル",
                            listOf(
                                StyleInfo("つよつよ", 110),
                                StyleInfo("へろへろ", 111),
                            ),
                        ),
                        CharacterInfo(
                            "猫使ビィ",
                            listOf(
                                StyleInfo("つよつよ", 112),
                            ),
                        ),
                        CharacterInfo(
                            "東北ずん子",
                            listOf(
                                StyleInfo("ノーマル", 107),
                            ),
                        ),
                        CharacterInfo(
                            "東北きりたん",
                            listOf(
                                StyleInfo("ノーマル", 108),
                            ),
                        ),
                        CharacterInfo(
                            "東北イタコ",
                            listOf(
                                StyleInfo("ノーマル", 109),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "22.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "あんこもん",
                            listOf(
                                StyleInfo("ノーマル", 113),
                                StyleInfo("つよつよ", 114),
                                StyleInfo("よわよわ", 115),
                                StyleInfo("けだるげ", 116),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "23.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "あんこもん",
                            listOf(
                                StyleInfo("ささやき", 117),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "24.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "夜語トバリ",
                            listOf(
                                StyleInfo("ノーマル", 118),
                                StyleInfo("明るい", 119),
                                StyleInfo("哀しみ", 120),
                                StyleInfo("呆れ", 121),
                            ),
                        ),
                        CharacterInfo(
                            "暁記ミタマ",
                            listOf(
                                StyleInfo("ノーマル", 122),
                                StyleInfo("怒り", 123),
                                StyleInfo("哀しみ", 124),
                                StyleInfo("ささやき", 125),
                            ),
                        ),
                        CharacterInfo(
                            "里石ユカ",
                            listOf(
                                StyleInfo("つぼみ", 126),
                            ),
                        ),
                    ),
            ),
            VoiceModelInfo(
                fileName = "25.vvm",
                characters =
                    listOf(
                        CharacterInfo(
                            "ブイブイ・コバコ",
                            listOf(
                                StyleInfo("ノーマル", 127),
                            ),
                        ),
                    ),
            ),
        )

    fun model(fileName: String): VoiceModelInfo? = models.firstOrNull { it.fileName == fileName }

    fun downloadUrl(fileName: String): String = "$BASE_URL/$VERSION/$fileName"

    /** 利用規約の原文（アプリ内で表示する）。 */
    const val TERMS_URL = "https://github.com/VOICEVOX/voicevox_vvm/blob/main/README.md"
}

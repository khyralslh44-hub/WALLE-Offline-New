package com.natureaidirector.app

/** Lightweight editing styles. Presets change the director's selection policy, not just effects. */
data class DirectorPreset(
    val id: String,
    val label: String,
    val description: String,
    val maxShots: Int,
    val sampleIntervalMs: Long,
    val qualityWeight: Double,
    val brainWeight: Double,
    val sceneWeight: Double,
    val faceWeight: Double,
    val preferredScenes: Set<String>,
    val motionTarget: Double
)

object DirectorPresetCatalog {
    val all = listOf(
        DirectorPreset("smart", "المخرج الذكي", "يوازن بين جودة الصورة والمشهد والإيقاع تلقائيًا", 12, 500L, .40, .40, .10, .10, emptySet(), 9.0),
        DirectorPreset("nature", "الطبيعة والسفر", "لقطات هادئة ومتنوعة مع أولوية للماء والغابات والجبال", 10, 700L, .46, .34, .15, .05, setOf("water", "forest", "snow", "weather"), 6.0),
        DirectorPreset("mall", "المولات والتسوق", "تنويع الممرات والمتاجر والحركة والوجوه", 12, 500L, .38, .36, .16, .10, setOf("city", "person"), 10.0),
        DirectorPreset("action", "الحركة والأكشن", "عينات أسرع ولقطات أكثر نشاطًا وإيقاعًا", 16, 350L, .34, .36, .12, .08, setOf("person", "animal", "city"), 18.0),
        DirectorPreset("social", "الأشخاص والسوشيال", "يراعي الوجوه واللقطات الواضحة والتنوع", 9, 500L, .36, .34, .08, .22, setOf("person"), 8.0),
        DirectorPreset("cinematic", "سينمائي هادئ", "لقطات أطول نسبيًا وانتقالات بصرية أقل اندفاعًا", 8, 800L, .48, .38, .10, .04, emptySet(), 5.0)
    )
    fun at(position: Int): DirectorPreset = all.getOrElse(position) { all.first() }
}

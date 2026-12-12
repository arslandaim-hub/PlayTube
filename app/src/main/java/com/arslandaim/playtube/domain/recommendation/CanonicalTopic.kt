/*
 * PlayTube Project Original (2026)
 * arslandaim-hub (GitHub.com/arslandaim-hub)
 * Licenced Under GPL-3.0+
*/
package com.arslandaim.playtube.domain.recommendation

import com.arslandaim.playtube.data.local.UserInterestEntity
import java.util.Locale

enum class TopicGroup(val displayName: String) {
    TECHNOLOGY("Technology"),
    ENTERTAINMENT("Entertainment"),
    KNOWLEDGE("Knowledge & Science"),
    LIFESTYLE("Lifestyle & Sports"),
    CULTURE("Culture & World")
}

/**
 * Closed, curated taxonomy of real human-readable content topics.
 *
 * Invariant: `user_interests` may ONLY store [CanonicalTopic.displayName] values from this
 * enum — never raw video title words, bigrams, or channel names.
 */
enum class CanonicalTopic(
    val displayName: String,
    val group: TopicGroup,
    val discoveryQueries: List<String>,
    val adjacentTopicNames: List<String>,
    internal val youtubeCategories: Set<String> = emptySet(),
    internal val aliases: Set<String> = emptySet(),
    internal val strongSignals: Set<String> = emptySet(),
    internal val mediumSignals: Set<String> = emptySet()
) {
    PROGRAMMING_DEV(
        displayName = "Programming & Dev",
        group = TopicGroup.TECHNOLOGY,
        discoveryQueries = listOf("software engineering deep dive", "programming tutorial explained"),
        adjacentTopicNames = listOf("AI & Tech", "Cybersecurity & Linux", "Hardware & Gadgets"),
        youtubeCategories = setOf("science & technology", "education"),
        aliases = setOf("programming", "coding", "software", "android", "app development", "developer", "web development", "kotlin", "python"),
        strongSignals = setOf(
            "programming", "coding", "kotlin", "jetpack compose", "android dev", "ios dev", "swiftui",
            "python", "javascript", "typescript", "rust", "golang", "c++", "java", "react", "nodejs",
            "software engineering", "leetcode", "system design", "git", "github", "docker", "kubernetes",
            "compiler", "algorithm", "backend", "frontend", "fullstack", "devops", "flutter", "gamedev"
        ),
        mediumSignals = setOf("developer", "code", "framework", "api", "database", "sql", "app", "ide", "sdk", "programming language")
    ),
    AI_TECH(
        displayName = "AI & Tech",
        group = TopicGroup.TECHNOLOGY,
        discoveryQueries = listOf("artificial intelligence explained", "technology documentary"),
        adjacentTopicNames = listOf("Programming & Dev", "Hardware & Gadgets", "Science & Space"),
        youtubeCategories = setOf("science & technology"),
        aliases = setOf("technology", "ai", "machine learning", "tech", "tech news", "artificial intelligence"),
        strongSignals = setOf(
            "artificial intelligence", "machine learning", "deep learning", "llm", "chatgpt", "openai",
            "gemini", "claude", "neural network", "generative ai", "robotics", "autonomous", "quantum computing",
            "semiconductor", "silicon valley", "tech news", "future tech"
        ),
        mediumSignals = setOf("ai", "ml", "tech", "technology", "innovation", "startup", "automation", "robot", "vr", "ar")
    ),
    HARDWARE_GADGETS(
        displayName = "Hardware & Gadgets",
        group = TopicGroup.TECHNOLOGY,
        discoveryQueries = listOf("tech gadgets review", "pc hardware benchmark"),
        adjacentTopicNames = listOf("AI & Tech", "Gaming", "DIY & Engineering"),
        youtubeCategories = setOf("science & technology"),
        aliases = setOf("hardware", "gadgets", "smartphones", "pc hardware"),
        strongSignals = setOf(
            "smartphone", "iphone", "galaxy", "pixel", "macbook", "laptop", "rtx", "gpu", "cpu",
            "nvidia", "amd", "intel", "pc build", "benchmark", "teardown", "headphones", "smartwatch",
            "ipad", "tablet", "oled", "monitor", "mechanical keyboard", "steam deck", "handheld"
        ),
        mediumSignals = setOf("hardware", "gadget", "gadgets", "unboxing", "hands on", "camera test", "battery test", "chipset", "processor")
    ),
    CYBERSECURITY_LINUX(
        displayName = "Cybersecurity & Linux",
        group = TopicGroup.TECHNOLOGY,
        discoveryQueries = listOf("linux open source", "cybersecurity explained"),
        adjacentTopicNames = listOf("Programming & Dev", "AI & Tech", "Hardware & Gadgets"),
        youtubeCategories = setOf("science & technology", "education"),
        aliases = setOf("cybersecurity", "linux", "open source", "privacy", "networking"),
        strongSignals = setOf(
            "linux", "ubuntu", "arch linux", "fedora", "debian", "cybersecurity", "infosec", "hacking",
            "ethical hacking", "penetration testing", "ctf", "malware", "reverse engineering", "homelab",
            "self hosted", "proxmox", "networking", "vpn", "encryption", "open source", "foss", "kernel"
        ),
        mediumSignals = setOf("security", "privacy", "terminal", "bash", "server", "firewall", "distro")
    ),
    GAMING(
        displayName = "Gaming",
        group = TopicGroup.ENTERTAINMENT,
        discoveryQueries = listOf("video game analysis essay", "gaming documentary"),
        adjacentTopicNames = listOf("Esports", "Hardware & Gadgets", "Anime & Animation"),
        youtubeCategories = setOf("gaming"),
        aliases = setOf("gaming", "video games", "games", "pc gaming"),
        strongSignals = setOf(
            "gameplay", "walkthrough", "playthrough", "speedrun", "minecraft", "fortnite", "elden ring",
            "gta", "zelda", "nintendo", "playstation", "ps5", "xbox", "steam", "indie game", "rpg",
            "mmorpg", "roguelike", "soulslike", "boss fight", "modding", "game design", "retro gaming",
            "cyberpunk", "valorant", "counter strike", "cs2", "dota", "league of legends", "roblox"
        ),
        mediumSignals = setOf("gaming", "gamer", "console", "dlc", "patch notes", "multiplayer", "co-op", "sandbox")
    ),
    ESPORTS(
        displayName = "Esports",
        group = TopicGroup.ENTERTAINMENT,
        discoveryQueries = listOf("esports tournament highlights", "competitive gaming analysis"),
        adjacentTopicNames = listOf("Gaming", "Sports & Fitness", "Hardware & Gadgets"),
        youtubeCategories = setOf("gaming"),
        aliases = setOf("esports", "competitive gaming"),
        strongSignals = setOf(
            "esports", "e-sports", "pro play", "worlds", "vct", "lcs", "lec", "blast premier",
            "major championship", "evo", "rlcs", "algs", "pro player", "scrims", "grand finals"
        ),
        mediumSignals = setOf("tournament", "championship", "ranked", "competitive", "qualifier", "roster")
    ),
    MUSIC(
        displayName = "Music",
        group = TopicGroup.ENTERTAINMENT,
        discoveryQueries = listOf("live music session", "music production breakdown"),
        adjacentTopicNames = listOf("Movies & TV", "Podcasts & Talks", "Design & Art"),
        youtubeCategories = setOf("music"),
        aliases = setOf("music", "songs", "concerts", "audio"),
        strongSignals = setOf(
            "music video", "official audio", "album", "acoustic", "concert", "live session", "tiny desk",
            "guitar", "piano", "drums", "violin", "orchestra", "symphony", "hip hop", "rap", "rock",
            "jazz", "lofi", "lo-fi", "edm", "synthwave", "soundtrack", "ost", "music theory", "music production",
            "ableton", "fl studio", "vocal", "remix", "instrumental", "cover song"
        ),
        mediumSignals = setOf("song", "singer", "band", "melody", "beat", "beats", "chord", "chords", "playlist", "lyrics")
    ),
    MOVIES_TV(
        displayName = "Movies & TV",
        group = TopicGroup.ENTERTAINMENT,
        discoveryQueries = listOf("film analysis video essay", "cinema storytelling breakdown"),
        adjacentTopicNames = listOf("Anime & Animation", "Comedy", "Photography & Film"),
        youtubeCategories = setOf("film & animation", "movies", "shows", "trailers"),
        aliases = setOf("movies", "film", "cinema", "tv shows", "entertainment", "entertainment news"),
        strongSignals = setOf(
            "movie review", "film analysis", "video essay", "cinematography", "screenwriting", "box office",
            "official trailer", "teaser trailer", "behind the scenes", "sound design", "director",
            "netflix", "hbo", "marvel", "star wars", "sci-fi movie", "horror movie", "ending explained",
            "tv series", "sitcom", "oscar", "oscars", "hollywood"
        ),
        mediumSignals = setOf("movie", "movies", "film", "cinema", "actor", "actress", "cast", "plot", "character", "trilogy")
    ),
    ANIME_ANIMATION(
        displayName = "Anime & Animation",
        group = TopicGroup.ENTERTAINMENT,
        discoveryQueries = listOf("animation breakdown essay", "anime analysis"),
        adjacentTopicNames = listOf("Movies & TV", "Gaming", "Design & Art"),
        youtubeCategories = setOf("film & animation"),
        aliases = setOf("anime", "animation", "manga", "cartoons"),
        strongSignals = setOf(
            "anime", "manga", "shonen", "seinen", "studio ghibli", "one piece", "naruto", "dragon ball",
            "jujutsu kaisen", "attack on titan", "demon slayer", "chainsaw man", "bleach", "sakuga",
            "2d animation", "3d animation", "blender animation", "stop motion", "pixar", "animated short", "vtuber"
        ),
        mediumSignals = setOf("animation", "animator", "animated", "cartoon", "comics", "webtoon", "cosplay")
    ),
    COMEDY(
        displayName = "Comedy",
        group = TopicGroup.ENTERTAINMENT,
        discoveryQueries = listOf("stand up comedy special", "comedy sketch"),
        adjacentTopicNames = listOf("Podcasts & Talks", "Movies & TV", "Lifestyle"),
        youtubeCategories = setOf("comedy"),
        aliases = setOf("comedy", "standup", "humor", "funny"),
        strongSignals = setOf(
            "stand up", "stand-up", "standup", "comedy special", "comedy sketch", "skit", "parody",
            "satire", "improv", "comedian", "roast", "late night", "bloopers"
        ),
        mediumSignals = setOf("comedy", "funny", "hilarious", "humor", "joke", "jokes", "meme", "memes")
    ),
    SCIENCE_SPACE(
        displayName = "Science & Space",
        group = TopicGroup.KNOWLEDGE,
        discoveryQueries = listOf("science documentary explained", "space astronomy discovery"),
        adjacentTopicNames = listOf("DIY & Engineering", "Nature & Wildlife", "AI & Tech"),
        youtubeCategories = setOf("science & technology", "education"),
        aliases = setOf("science", "astronomy", "space", "physics", "chemistry", "biology", "geology", "climate"),
        strongSignals = setOf(
            "physics", "quantum", "astronomy", "astrophysics", "cosmology", "nasa", "spacex", "james webb",
            "black hole", "relativity", "chemistry", "biology", "neuroscience", "genetics", "dna",
            "evolution", "geology", "paleontology", "climate science", "mathematics", "calculus",
            "science experiment", "particle physics", "solar system", "exoplanet", "rocket launch"
        ),
        mediumSignals = setOf("science", "scientific", "scientist", "universe", "galaxy", "planet", "atom", "molecule", "experiment", "lab")
    ),
    HISTORY_DOCS(
        displayName = "History & Documentaries",
        group = TopicGroup.KNOWLEDGE,
        discoveryQueries = listOf("history documentary explained", "mini documentary"),
        adjacentTopicNames = listOf("Science & Space", "News & World Affairs", "Education & Tutorials"),
        youtubeCategories = setOf("education", "news & politics"),
        aliases = setOf("history", "documentary", "documentaries", "philosophy"),
        strongSignals = setOf(
            "documentary", "world war", "ww2", "ww1", "ancient history", "roman empire", "medieval",
            "archaeology", "civilization", "cold war", "biography", "historical", "mythology",
            "philosophy", "stoicism", "geopolitics", "empire", "dynasty", "timeline", "true story"
        ),
        mediumSignals = setOf("history", "century", "ancient", "war", "kingdom", "battle", "museum", "archive")
    ),
    EDUCATION_TUTORIALS(
        displayName = "Education & Tutorials",
        group = TopicGroup.KNOWLEDGE,
        discoveryQueries = listOf("educational explainer", "university lecture"),
        adjacentTopicNames = listOf("Science & Space", "History & Documentaries", "Programming & Dev"),
        youtubeCategories = setOf("education"),
        aliases = setOf("education", "tutorials", "english", "spanish", "study tips", "college", "university", "learning"),
        strongSignals = setOf(
            "full course", "crash course", "lecture", "university", "study tips", "exam prep", "language learning",
            "learn english", "learn spanish", "learn japanese", "grammar", "vocabulary", "math tutorial",
            "linear algebra", "statistics", "ted-ed", "mit opencourseware", "khan academy", "lesson"
        ),
        mediumSignals = setOf("tutorial", "explained", "course", "learn", "education", "educational", "study", "student", "professor", "syllabus")
    ),
    FINANCE_BUSINESS(
        displayName = "Finance & Business",
        group = TopicGroup.KNOWLEDGE,
        discoveryQueries = listOf("economics business case study", "personal finance explained"),
        adjacentTopicNames = listOf("News & World Affairs", "AI & Tech", "Education & Tutorials"),
        youtubeCategories = setOf("education", "news & politics"),
        aliases = setOf("finance", "economics", "business", "marketing", "investing"),
        strongSignals = setOf(
            "personal finance", "investing", "stock market", "index fund", "etf", "real estate",
            "economics", "macroeconomics", "inflation", "central bank", "entrepreneurship", "business model",
            "case study", "marketing strategy", "accounting", "valuation", "wealth", "crypto", "bitcoin",
            "supply chain", "startup founder", "venture capital"
        ),
        mediumSignals = setOf("finance", "financial", "economy", "economic", "business", "company", "market", "money", "budget", "tax")
    ),
    DIY_ENGINEERING(
        displayName = "DIY & Engineering",
        group = TopicGroup.KNOWLEDGE,
        discoveryQueries = listOf("engineering project build", "woodworking electronics diy"),
        adjacentTopicNames = listOf("Hardware & Gadgets", "Science & Space", "Automotive"),
        youtubeCategories = setOf("science & technology", "howto & style"),
        aliases = setOf("engineering", "inventions", "diy", "maker", "woodworking"),
        strongSignals = setOf(
            "engineering", "mechanical engineering", "electrical engineering", "civil engineering",
            "3d printing", "arduino", "raspberry pi", "esp32", "electronics", "soldering", "pcb",
            "woodworking", "metalworking", "machining", "cnc", "welding", "restoration", "workshop",
            "invention", "prototype", "architecture", "bridge", "aerospace"
        ),
        mediumSignals = setOf("diy", "build", "built", "maker", "craft", "tools", "repair", "fix", "homemade", "blueprint")
    ),
    SPORTS_FITNESS(
        displayName = "Sports & Fitness",
        group = TopicGroup.LIFESTYLE,
        discoveryQueries = listOf("sports highlights analysis", "strength training fitness science"),
        adjacentTopicNames = listOf("Health & Wellness", "Esports", "Automotive"),
        youtubeCategories = setOf("sports"),
        aliases = setOf("sports", "football", "soccer", "fitness", "gym", "sports news", "workout"),
        strongSignals = setOf(
            "football", "soccer", "champions league", "premier league", "nba", "basketball", "nfl",
            "cricket", "tennis", "ufc", "mma", "boxing", "wrestling", "olympics", "baseball", "hockey",
            "golf", "athletics", "marathon", "running", "calisthenics", "powerlifting", "bodybuilding",
            "hypertrophy", "workout routine", "gym", "crossfit", "cycling", "swimming"
        ),
        mediumSignals = setOf("sports", "sport", "fitness", "workout", "training", "match", "highlights", "athlete", "coach", "league")
    ),
    HEALTH_WELLNESS(
        displayName = "Health & Wellness",
        group = TopicGroup.LIFESTYLE,
        discoveryQueries = listOf("health science medical explained", "productivity mindfulness"),
        adjacentTopicNames = listOf("Sports & Fitness", "Science & Space", "Lifestyle"),
        youtubeCategories = setOf("education", "howto & style", "people & blogs"),
        aliases = setOf("health", "mental health", "meditation", "self improvement", "productivity", "motivation"),
        strongSignals = setOf(
            "mental health", "meditation", "mindfulness", "sleep science", "nutrition", "medicine",
            "doctor explains", "psychology", "therapy", "self improvement", "habit", "habits",
            "productivity", "time management", "focus", "burnout", "longevity", "skincare", "yoga"
        ),
        mediumSignals = setOf("health", "healthy", "wellness", "diet", "stress", "anxiety", "motivation", "routine", "medical")
    ),
    COOKING_FOOD(
        displayName = "Cooking & Food",
        group = TopicGroup.LIFESTYLE,
        discoveryQueries = listOf("chef cooking recipe technique", "street food culinary"),
        adjacentTopicNames = listOf("Travel", "Health & Wellness", "Lifestyle"),
        youtubeCategories = setOf("howto & style", "people & blogs"),
        aliases = setOf("cooking", "food", "recipes", "baking", "culinary"),
        strongSignals = setOf(
            "recipe", "cooking", "baking", "chef", "michelin", "street food", "culinary", "sourdough",
            "ramen", "pasta", "steak", "bbq", "barbecue", "smoking meat", "fermentation", "espresso",
            "coffee", "pastry", "dessert", "meal prep", "kitchen", "taste test", "food review"
        ),
        mediumSignals = setOf("food", "cook", "bake", "dish", "ingredients", "restaurant", "dinner", "breakfast", "delicious")
    ),
    AUTOMOTIVE(
        displayName = "Automotive",
        group = TopicGroup.LIFESTYLE,
        discoveryQueries = listOf("car review automotive engineering", "motorsport f1 analysis"),
        adjacentTopicNames = listOf("DIY & Engineering", "Sports & Fitness", "Hardware & Gadgets"),
        youtubeCategories = setOf("autos & vehicles"),
        aliases = setOf("automotive", "cars", "motorsport", "f1", "motorcycles", "vehicles"),
        strongSignals = setOf(
            "formula 1", "f1", "motorsport", "nascar", "motogp", "rally", "supercar", "hypercar",
            "porsche", "ferrari", "lamborghini", "bmw", "mercedes", "toyota", "honda", "tesla",
            "electric vehicle", "ev review", "car review", "drag race", "horsepower", "turbo",
            "engine rebuild", "motorcycle", "offroad", "overlanding", "detailing"
        ),
        mediumSignals = setOf("car", "cars", "auto", "automotive", "vehicle", "truck", "driving", "driver", "engine", "track")
    ),
    NATURE_WILDLIFE(
        displayName = "Nature & Wildlife",
        group = TopicGroup.LIFESTYLE,
        discoveryQueries = listOf("wildlife nature documentary", "ocean marine biology"),
        adjacentTopicNames = listOf("Science & Space", "Travel", "Photography & Film"),
        youtubeCategories = setOf("pets & animals"),
        aliases = setOf("nature", "wildlife", "animals", "pets", "science & nature"),
        strongSignals = setOf(
            "wildlife", "national geographic", "deep sea", "marine biology", "rainforest", "safari",
            "national park", "birdwatching", "aquarium", "terrarium", "gardening", "botany",
            "ecosystem", "endangered", "conservation", "pet care", "dog training", "cat", "puppy"
        ),
        mediumSignals = setOf("nature", "animal", "animals", "ocean", "forest", "mountain", "wild", "species", "pets")
    ),
    TRAVEL(
        displayName = "Travel",
        group = TopicGroup.LIFESTYLE,
        discoveryQueries = listOf("travel documentary exploring", "cultural travel vlog"),
        adjacentTopicNames = listOf("Cooking & Food", "Nature & Wildlife", "Photography & Film"),
        youtubeCategories = setOf("travel & events"),
        aliases = setOf("travel", "aviation", "backpacking", "adventure"),
        strongSignals = setOf(
            "travel vlog", "travel guide", "backpacking", "solo travel", "itinerary", "nomad",
            "aviation", "flight review", "first class", "train journey", "sleeper train", "road trip",
            "camping", "bushcraft", "hiking", "trekking", "expedition", "vanlife", "exploring"
        ),
        mediumSignals = setOf("travel", "trip", "journey", "destination", "hotel", "airline", "airport", "adventure", "country", "city")
    ),
    DESIGN_ART(
        displayName = "Design & Art",
        group = TopicGroup.CULTURE,
        discoveryQueries = listOf("graphic design illustration process", "digital art tutorial"),
        adjacentTopicNames = listOf("Photography & Film", "Anime & Animation", "DIY & Engineering"),
        youtubeCategories = setOf("howto & style", "education", "film & animation"),
        aliases = setOf("design", "art", "drawing", "illustration", "ui", "ux"),
        strongSignals = setOf(
            "graphic design", "ui design", "ux design", "figma", "photoshop", "illustrator", "procreate",
            "blender 3d", "3d modeling", "digital art", "concept art", "character design", "watercolor",
            "oil painting", "sketchbook", "typography", "branding", "interior design", "industrial design",
            "sculpture", "calligraphy"
        ),
        mediumSignals = setOf("design", "designer", "art", "artist", "drawing", "painting", "illustration", "sketch", "creative", "aesthetic")
    ),
    PHOTOGRAPHY_FILM(
        displayName = "Photography & Film",
        group = TopicGroup.CULTURE,
        discoveryQueries = listOf("photography filmmaking tips", "color grading cinematography"),
        adjacentTopicNames = listOf("Movies & TV", "Design & Art", "Hardware & Gadgets"),
        youtubeCategories = setOf("film & animation", "howto & style", "science & technology"),
        aliases = setOf("photography", "filmmaking", "videography", "cameras"),
        strongSignals = setOf(
            "photography", "street photography", "portrait photography", "landscape photography",
            "filmmaking", "videography", "color grading", "davinci resolve", "premiere pro", "after effects",
            "final cut", "sony alpha", "canon", "nikon", "fujifilm", "leica", "mirrorless", "lens review",
            "lighting setup", "analog film", "35mm", "drone footage"
        ),
        mediumSignals = setOf("camera", "lens", "photo", "photographer", "filmmaker", "editing", "footage", "cinematic")
    ),
    NEWS_WORLD(
        displayName = "News & World Affairs",
        group = TopicGroup.CULTURE,
        discoveryQueries = listOf("world news journalism analysis", "current events explained"),
        adjacentTopicNames = listOf("History & Documentaries", "Finance & Business", "Podcasts & Talks"),
        youtubeCategories = setOf("news & politics", "nonprofits & activism"),
        aliases = setOf("news", "world news", "current events", "politics", "politics news", "debates", "journalism"),
        strongSignals = setOf(
            "breaking news", "world news", "journalism", "investigative", "geopolitics", "foreign policy",
            "election", "parliament", "congress", "united nations", "diplomacy", "international relations",
            "public policy", "global economy", "press conference", "special report"
        ),
        mediumSignals = setOf("news", "politics", "political", "government", "report", "debate", "policy", "global", "world")
    ),
    PODCASTS_TALKS(
        displayName = "Podcasts & Talks",
        group = TopicGroup.CULTURE,
        discoveryQueries = listOf("long form interview podcast", "interesting talks discussion"),
        adjacentTopicNames = listOf("Comedy", "News & World Affairs", "Science & Space"),
        youtubeCategories = setOf("people & blogs", "entertainment", "news & politics"),
        aliases = setOf("podcasts", "podcast", "interviews", "talks"),
        strongSignals = setOf(
            "podcast", "full episode", "full interview", "roundtable", "panel discussion", "ted talk",
            "tedx", "fireside chat", "keynote", "q&a", "deep conversation", "podcast clips"
        ),
        mediumSignals = setOf("interview", "conversation", "discussion", "host", "guest", "talk")
    ),
    LIFESTYLE(
        displayName = "Lifestyle",
        group = TopicGroup.LIFESTYLE,
        discoveryQueries = listOf("minimalism lifestyle documentary", "daily routine organization"),
        adjacentTopicNames = listOf("Health & Wellness", "Travel", "Cooking & Food"),
        youtubeCategories = setOf("people & blogs", "howto & style"),
        aliases = setOf("lifestyle", "minimalism", "fashion", "vlogs"),
        strongSignals = setOf(
            "minimalism", "desk setup", "room tour", "apartment tour", "house tour", "organization",
            "declutter", "capsule wardrobe", "menswear", "streetwear", "fashion", "everyday carry",
            "edc", "day in the life", "morning routine", "night routine", "slow living"
        ),
        mediumSignals = setOf("lifestyle", "minimalist", "aesthetic", "setup", "home", "style", "outfit")
    );

    companion object {
        private val byDisplayNameLower: Map<String, CanonicalTopic> =
            entries.associateBy { it.displayName.lowercase(Locale.ROOT) }

        private val byNameLower: Map<String, CanonicalTopic> =
            entries.associateBy { it.name.lowercase(Locale.ROOT) }

        private val byAliasLower: Map<String, CanonicalTopic> = buildMap {
            for (topic in CanonicalTopic.entries) {
                for (alias in topic.aliases) {
                    putIfAbsent(alias.lowercase(Locale.ROOT), topic)
                }
            }
        }

        fun fromDisplayName(name: String): CanonicalTopic? {
            val trimmed = name.trim().lowercase(Locale.ROOT)
            return byDisplayNameLower[trimmed] ?: byNameLower[trimmed]
        }

        fun fromAliasOrName(raw: String): CanonicalTopic? {
            val trimmed = raw.trim().lowercase(Locale.ROOT)
            return byDisplayNameLower[trimmed]
                ?: byNameLower[trimmed]
                ?: byAliasLower[trimmed]
        }

        fun grouped(): Map<TopicGroup, List<CanonicalTopic>> =
            entries.groupBy { it.group }
    }
}

/**
 * Classifies videos into closed [CanonicalTopic] entries using structured YouTube metadata
 * (`category` + `tags`) and bounded title cues — discarding all raw words afterwards so
 * noisy title keywords NEVER enter `user_interests`.
 */
object TopicClassifier {

    // Direct 1-to-1 YouTube categories that unambiguously map to a canonical topic
    private val DIRECT_YOUTUBE_CATEGORIES: Map<String, CanonicalTopic> = mapOf(
        "gaming" to CanonicalTopic.GAMING,
        "music" to CanonicalTopic.MUSIC,
        "autos & vehicles" to CanonicalTopic.AUTOMOTIVE,
        "sports" to CanonicalTopic.SPORTS_FITNESS,
        "comedy" to CanonicalTopic.COMEDY,
        "pets & animals" to CanonicalTopic.NATURE_WILDLIFE,
        "travel & events" to CanonicalTopic.TRAVEL,
        "news & politics" to CanonicalTopic.NEWS_WORLD,
        "nonprofits & activism" to CanonicalTopic.NEWS_WORLD,
        "movies" to CanonicalTopic.MOVIES_TV,
        "shows" to CanonicalTopic.MOVIES_TV,
        "trailers" to CanonicalTopic.MOVIES_TV
    )

    // Broad YouTube categories that benefit from tag/title refinement into a specific sub-topic
    private val BROAD_CATEGORY_FALLBACK: Map<String, CanonicalTopic> = mapOf(
        "science & technology" to CanonicalTopic.AI_TECH,
        "education" to CanonicalTopic.EDUCATION_TUTORIALS,
        "film & animation" to CanonicalTopic.MOVIES_TV,
        "howto & style" to CanonicalTopic.LIFESTYLE,
        "entertainment" to CanonicalTopic.MOVIES_TV,
        "people & blogs" to CanonicalTopic.LIFESTYLE
    )

    private val WORD_SPLIT_REGEX = Regex("[^a-z0-9+#&-]+")

    /**
     * Classifies a video into up to [maxTopics] canonical topics with normalized confidence weights
     * in `(0.0, 1.0]`. Returns an empty list if there isn't enough clean signal (preferring no
     * update over noisy guesses).
     */
    fun classifyVideo(
        category: String? = null,
        tags: List<String> = emptyList(),
        title: String = "",
        description: String? = null,
        maxTopics: Int = 2
    ): List<Pair<CanonicalTopic, Float>> {
        val scores = mutableMapOf<CanonicalTopic, Float>()
        val normalizedCategory = category?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }

        // 1. Primary signal: YouTube's official StreamInfo.category
        if (normalizedCategory != null) {
            DIRECT_YOUTUBE_CATEGORIES[normalizedCategory]?.let { direct ->
                scores[direct] = (scores[direct] ?: 0f) + 3.0f
            }
        }

        // 2. Secondary signal: creator tags (higher precision than clickbait titles)
        val cleanTagsText = tags.joinToString(" ").lowercase(Locale.ROOT)
        val cleanTagsTokens = tokenizeForMatching(cleanTagsText)
        if (cleanTagsTokens.isNotEmpty()) {
            scoreAgainstTaxonomy(
                rawLower = cleanTagsText,
                tokens = cleanTagsTokens,
                strongWeight = 2.4f,
                mediumWeight = 1.1f,
                scores = scores
            )
        }

        // 3. Tertiary signal: title cues (bounded word matching, discarded after classification)
        val cleanTitle = title.lowercase(Locale.ROOT)
        val titleTokens = tokenizeForMatching(cleanTitle)
        if (titleTokens.isNotEmpty()) {
            scoreAgainstTaxonomy(
                rawLower = cleanTitle,
                tokens = titleTokens,
                strongWeight = 1.8f,
                mediumWeight = 0.8f,
                scores = scores
            )
        }

        // 4. Optional short description head (only if category & tags gave little signal)
        if (scores.values.maxOrNull().let { it == null || it < 1.8f } && !description.isNullOrBlank()) {
            val descHead = description.take(280).lowercase(Locale.ROOT)
            val descTokens = tokenizeForMatching(descHead)
            if (descTokens.isNotEmpty()) {
                scoreAgainstTaxonomy(
                    rawLower = descHead,
                    tokens = descTokens,
                    strongWeight = 1.0f,
                    mediumWeight = 0.4f,
                    scores = scores
                )
            }
        }

        // 5. Broad category tie-breaker / fallback: boosts sub-topics compatible with YouTube's category
        if (normalizedCategory != null) {
            val compatibleTopics = CanonicalTopic.entries.filter { normalizedCategory in it.youtubeCategories }
            var boostedAny = false
            for (topic in compatibleTopics) {
                val existing = scores[topic] ?: 0f
                if (existing > 0f) {
                    scores[topic] = existing + 1.2f
                    boostedAny = true
                }
            }
            if (!boostedAny && scores.isEmpty()) {
                BROAD_CATEGORY_FALLBACK[normalizedCategory]?.let { fallback ->
                    scores[fallback] = 2.0f
                }
            }
        }

        // Require minimum confidence threshold so vague clickbait titles don't pollute the profile
        val confident = scores.entries
            .filter { it.value >= 1.5f }
            .sortedByDescending { it.value }
            .take(maxTopics)

        if (confident.isEmpty()) return emptyList()

        val topScore = confident.first().value.coerceAtLeast(1f)
        return confident.mapIndexed { index, (topic, rawScore) ->
            val normalized = if (index == 0) 1.0f else (rawScore / topScore).coerceIn(0.35f, 0.75f)
            topic to normalized
        }
    }

    /**
     * Resolves an onboarding selection, topic label, or legacy keyword to a single [CanonicalTopic],
     * or returns null if the input is unmappable noise (e.g. random title word or channel name).
     */
    fun resolveTopic(input: String): CanonicalTopic? {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return null

        CanonicalTopic.fromAliasOrName(trimmed)?.let { return it }

        val classified = classifyVideo(title = trimmed, maxTopics = 1)
        return classified.firstOrNull()?.first
    }

    /**
     * Checks whether a stored `user_interests` key is already a valid canonical topic name.
     */
    fun isCanonicalTopicName(keyword: String): Boolean =
        CanonicalTopic.fromDisplayName(keyword) != null

    /**
     * Migrates/normalizes legacy `user_interests` rows (which may contain noisy title words,
     * bigrams, or channel names) into clean canonical topics.
     *
     * Unmappable noise words are pruned so the PlayTube Engine profile stays strictly topic-based.
     */
    fun normalizeLegacyInterests(entries: List<UserInterestEntity>): List<UserInterestEntity> {
        if (entries.isEmpty()) return emptyList()

        val foldedWeights = mutableMapOf<CanonicalTopic, Float>()
        val latestTimestamp = mutableMapOf<CanonicalTopic, Long>()

        for (entry in entries) {
            if (entry.weight <= 0.05f) continue
            val direct = CanonicalTopic.fromDisplayName(entry.keyword)
            val resolved = direct ?: resolveTopic(entry.keyword) ?: continue

            // Direct canonical entries keep full weight; folded legacy keywords contribute gently
            // so a dozen old raw title words don't create an artificially inflated spike.
            val contribution = if (direct != null) entry.weight else (entry.weight * 0.45f).coerceAtMost(6.0f)
            val updatedWeight = ((foldedWeights[resolved] ?: 0f) + contribution).coerceAtMost(50.0f)
            foldedWeights[resolved] = updatedWeight
            latestTimestamp[resolved] = maxOf(latestTimestamp[resolved] ?: 0L, entry.lastUpdated)
        }

        return foldedWeights.entries
            .sortedByDescending { it.value }
            .map { (topic, weight) ->
                UserInterestEntity(
                    keyword = topic.displayName,
                    weight = weight,
                    lastUpdated = latestTimestamp[topic] ?: System.currentTimeMillis()
                )
            }
    }

    private fun tokenizeForMatching(lowerText: String): Set<String> {
        if (lowerText.isBlank()) return emptySet()
        return lowerText
            .split(WORD_SPLIT_REGEX)
            .filter { it.isNotBlank() }
            .toSet()
    }

    private fun scoreAgainstTaxonomy(
        rawLower: String,
        tokens: Set<String>,
        strongWeight: Float,
        mediumWeight: Float,
        scores: MutableMap<CanonicalTopic, Float>
    ) {
        for (topic in CanonicalTopic.entries) {
            var topicDelta = 0f
            for (signal in topic.strongSignals) {
                if (matchesSignal(signal, rawLower, tokens)) {
                    topicDelta += strongWeight
                }
            }
            for (signal in topic.mediumSignals) {
                if (matchesSignal(signal, rawLower, tokens)) {
                    topicDelta += mediumWeight
                }
            }
            if (topicDelta > 0f) {
                // Cap per-pass contribution so tag-stuffing on a single video cannot skew scores
                scores[topic] = (scores[topic] ?: 0f) + topicDelta.coerceAtMost(4.5f)
            }
        }
    }

    private fun matchesSignal(signal: String, rawLower: String, tokens: Set<String>): Boolean {
        return if (' ' in signal || '-' in signal) {
            containsPhraseWithBoundaries(rawLower, signal)
        } else {
            signal in tokens
        }
    }

    private fun containsPhraseWithBoundaries(text: String, phrase: String): Boolean {
        var idx = text.indexOf(phrase)
        while (idx >= 0) {
            val beforeOk = idx == 0 || !text[idx - 1].isLetterOrDigit()
            val afterIdx = idx + phrase.length
            val afterOk = afterIdx >= text.length || !text[afterIdx].isLetterOrDigit()
            if (beforeOk && afterOk) return true
            idx = text.indexOf(phrase, idx + 1)
        }
        return false
    }
}

package com.silpa.engine

/** The second half of the bundled library: 150 brushes in 10 sets. */
internal fun moreBrushes(): List<BrushSettings> = buildList {
    fun b(set: String, name: String, f: BrushSettings.() -> BrushSettings) = add(BrushSettings(id = "$set/$name", name = name, set = set).f())

    // Concept: fast blocking and shape-design brushes.
    val c = "Concept"
    b(c, "Block In") { copy(tip = TipShape.Square, hardness = 0.95f, size = 60f, minSize = 0.6f, opacityPressure = true, spacing = 0.05f) }
    b(c, "Hard Chisel") { copy(tip = TipShape.Flat, roundness = 0.35f, size = 40f, followDirection = true, opacityPressure = true, spacing = 0.025f) }
    b(c, "Soft Chisel") { copy(tip = TipShape.Flat, roundness = 0.4f, hardness = 0.5f, size = 45f, followDirection = true, flow = 0.6f, spacing = 0.025f) }
    b(c, "Silhouette") { copy(tip = TipShape.Round, hardness = 1f, size = 50f, minSize = 0.5f, smoothing = 0.3f) }
    b(c, "Shape Cutter") { copy(tip = TipShape.Square, hardness = 1f, size = 40f, sizePressure = false, angle = 45f) }
    b(c, "Rough Blocker") { copy(tip = TipShape.Chalk, size = 55f, grain = 0.4f, opacityPressure = true, angleJitter = 0.1f) }
    b(c, "Value Sketch") { copy(tip = TipShape.Round, hardness = 0.6f, size = 35f, opacity = 0.5f, opacityPressure = true) }
    b(c, "Thumbnail Marker") { copy(tip = TipShape.Square, hardness = 0.9f, size = 14f, opacity = 0.8f, flow = 0.7f, sizePressure = false) }
    b(c, "Speed Painter") { copy(tip = TipShape.Bristle, size = 50f, followDirection = true, opacityPressure = true, wetMix = 0.15f) }
    b(c, "Edge Lost") { copy(tip = TipShape.Round, hardness = 0.1f, size = 70f, flow = 0.25f, opacityPressure = true) }
    b(c, "Rake Blocker") { copy(tip = TipShape.Rake, size = 45f, followDirection = true, opacityPressure = true, grain = 0.2f) }
    b(c, "Scatter Shapes") { copy(tip = TipShape.Triangle, size = 30f, scatter = 1.2f, sizeJitter = 0.7f, angleJitter = 1f, spacing = 0.7f) }
    b(c, "Mecha Plates") { copy(tip = TipShape.Square, size = 30f, sizeJitter = 0.6f, scatter = 0.8f, angleJitter = 0.05f, spacing = 0.9f, roundness = 0.5f) }
    b(c, "Texture Blocker") { copy(tip = TipShape.Square, size = 60f, grain = 0.6f, grainScale = 1.5f, dualTip = TipShape.Chalk, dualScale = 0.8f) }
    b(c, "Lasso Fill Look") { copy(tip = TipShape.Round, hardness = 1f, size = 80f, sizePressure = false, smoothing = 0.7f) }

    // Oils & Gouache
    val o = "Oils & Gouache"
    b(o, "Filbert") { copy(tip = TipShape.Bristle, roundness = 0.7f, size = 40f, followDirection = true, wetMix = 0.35f, opacityPressure = true) }
    b(o, "Flat Bristle") { copy(tip = TipShape.Bristle, roundness = 0.35f, size = 45f, followDirection = true, wetMix = 0.3f) }
    b(o, "Round Sable") { copy(tip = TipShape.Round, hardness = 0.75f, size = 18f, wetMix = 0.25f, opacityPressure = true) }
    b(o, "Impasto") { copy(tip = TipShape.Bristle, size = 50f, followDirection = true, wetMix = 0.55f, grain = 0.35f) }
    b(o, "Palette Knife") { copy(tip = TipShape.Flat, roundness = 0.15f, size = 55f, followDirection = true, wetMix = 0.6f, sizePressure = false, spacing = 0.025f) }
    b(o, "Dry Brush") { copy(tip = TipShape.Rake, size = 45f, followDirection = true, grain = 0.75f, opacityPressure = true) }
    b(o, "Scumble") { copy(tip = TipShape.Charcoal, size = 60f, opacity = 0.6f, grain = 0.6f, wetMix = 0.2f, angleJitter = 1f) }
    b(o, "Glaze") { copy(tip = TipShape.Round, hardness = 0.3f, size = 70f, opacity = 0.25f, flow = 0.4f) }
    b(o, "Gouache Flat") { copy(tip = TipShape.Flat, roundness = 0.4f, hardness = 0.9f, size = 35f, followDirection = true, wetMix = 0.1f) }
    b(o, "Gouache Round") { copy(tip = TipShape.Round, hardness = 0.85f, size = 25f, wetMix = 0.15f, opacityPressure = false) }
    b(o, "Thick Oil") { copy(tip = TipShape.Bristle, size = 55f, followDirection = true, wetMix = 0.75f) }
    b(o, "Blender Fan") { copy(tip = TipShape.Rake, size = 60f, followDirection = true, mode = BrushMode.Smudge, smudgeStrength = 0.55f) }
    b(o, "Rigger") { copy(tip = TipShape.Round, hardness = 0.8f, size = 6f, minSize = 0.1f, wetMix = 0.2f, smoothing = 0.5f) }
    b(o, "Underpainting") { copy(tip = TipShape.Chalk, size = 80f, opacity = 0.5f, flow = 0.5f, grain = 0.4f) }
    b(o, "Canvas Drag") { copy(tip = TipShape.Bristle, size = 40f, grain = 0.85f, grainScale = 0.8f, followDirection = true, opacityPressure = true) }

    // Pastels & Crayons
    val p = "Pastels & Crayons"
    b(p, "Soft Pastel") { copy(tip = TipShape.Chalk, size = 30f, grain = 0.8f, opacityPressure = true, followDirection = true) }
    b(p, "Hard Pastel") { copy(tip = TipShape.Chalk, size = 16f, grain = 0.65f, hardness = 0.9f, opacityPressure = true) }
    b(p, "Oil Pastel") { copy(tip = TipShape.Chalk, size = 24f, grain = 0.5f, wetMix = 0.25f, followDirection = true) }
    b(p, "Wax Crayon") { copy(tip = TipShape.Pencil, size = 18f, grain = 0.9f, grainScale = 1.4f, opacityPressure = true) }
    b(p, "Kid Crayon") { copy(tip = TipShape.Pencil, size = 22f, grain = 0.95f, grainScale = 2f, sizeJitter = 0.1f) }
    b(p, "Conte") { copy(tip = TipShape.Charcoal, size = 14f, grain = 0.7f, followDirection = true, opacityPressure = true) }
    b(p, "Sanguine") { copy(tip = TipShape.Charcoal, size = 18f, grain = 0.75f, opacity = 0.85f, followDirection = true) }
    b(p, "Pastel Pencil") { copy(tip = TipShape.Pencil, size = 7f, grain = 0.7f, opacityPressure = true) }
    b(p, "Pastel Blender") { copy(tip = TipShape.Chalk, size = 35f, mode = BrushMode.Smudge, smudgeStrength = 0.6f, grain = 0.5f) }
    b(p, "Side Stroke") { copy(tip = TipShape.Flat, roundness = 0.3f, size = 50f, grain = 0.85f, followDirection = true, sizePressure = false, opacityPressure = true, spacing = 0.025f) }
    b(p, "Chalkboard") { copy(tip = TipShape.Chalk, size = 20f, grain = 0.9f, grainScale = 0.7f, opacity = 0.9f) }
    b(p, "Sidewalk Chalk") { copy(tip = TipShape.Chalk, size = 40f, grain = 0.95f, grainScale = 2.2f, sizeJitter = 0.15f) }
    b(p, "Colored Pencil") { copy(tip = TipShape.Pencil, size = 6f, grain = 0.6f, opacity = 0.85f, opacityPressure = true, minSize = 0.6f) }
    b(p, "Watercolor Pencil") { copy(tip = TipShape.Pencil, size = 8f, grain = 0.6f, wetMix = 0.3f, opacityPressure = true) }
    b(p, "Pastel Dust") { copy(tip = TipShape.Speckle, size = 40f, scatter = 0.6f, flow = 0.4f, opacity = 0.7f) }

    // Ink Wash & Sumi
    val w = "Ink Wash"
    b(w, "Sumi Brush") { copy(tip = TipShape.Leaf, size = 30f, minSize = 0.05f, followDirection = true, pressureGamma = 1.4f, smoothing = 0.4f) }
    b(w, "Bamboo Leaf") { copy(tip = TipShape.Leaf, size = 45f, minSize = 0.1f, followDirection = true, pressureGamma = 1.8f) }
    b(w, "Light Wash") { copy(tip = TipShape.Cloud, size = 80f, opacity = 0.25f, flow = 0.2f, wetMix = 0.4f) }
    b(w, "Mid Wash") { copy(tip = TipShape.Cloud, size = 70f, opacity = 0.45f, flow = 0.3f, wetMix = 0.4f) }
    b(w, "Dark Wash") { copy(tip = TipShape.Cloud, size = 60f, opacity = 0.75f, flow = 0.4f, wetMix = 0.3f) }
    b(w, "Dry Ink") { copy(tip = TipShape.Rake, size = 30f, grain = 0.8f, followDirection = true, velocityThin = 0.4f) }
    b(w, "Flying White") { copy(tip = TipShape.Bristle, size = 35f, grain = 0.9f, followDirection = true, velocityThin = 0.6f) }
    b(w, "Ink Splash") { copy(tip = TipShape.Splatter, size = 60f, scatter = 0.8f, sizeJitter = 0.6f, angleJitter = 1f, spacing = 1.2f) }
    b(w, "Ink Drip") { copy(tip = TipShape.Round, hardness = 1f, size = 10f, scatter = 0.4f, sizeJitter = 0.8f, spacing = 0.9f) }
    b(w, "Bleeding Ink") { copy(tip = TipShape.Cloud, size = 40f, opacity = 0.8f, wetMix = 0.6f, mode = BrushMode.Paint) }
    b(w, "Brush Pen") { copy(tip = TipShape.Round, hardness = 0.95f, size = 14f, minSize = 0.03f, pressureGamma = 1.6f, smoothing = 0.5f) }
    b(w, "Fude") { copy(tip = TipShape.Leaf, size = 16f, minSize = 0.05f, followDirection = true, smoothing = 0.55f) }
    b(w, "Seal Stamp") { copy(tip = TipShape.Square, size = 40f, sizePressure = false, grain = 0.7f, spacing = 3f) }
    b(w, "Mist") { copy(tip = TipShape.Round, hardness = 0f, size = 120f, flow = 0.08f, sizePressure = false) }
    b(w, "Ink Blender") { copy(tip = TipShape.Cloud, size = 60f, mode = BrushMode.Smudge, smudgeStrength = 0.5f) }

    // Anime & Cel
    val a = "Anime & Cel"
    b(a, "G-Pen") { copy(tip = TipShape.Round, hardness = 1f, size = 7f, minSize = 0.02f, pressureGamma = 1.3f, smoothing = 0.5f) }
    b(a, "Maru Pen") { copy(tip = TipShape.Round, hardness = 1f, size = 3f, minSize = 0.1f, smoothing = 0.5f) }
    b(a, "Saji Pen") { copy(tip = TipShape.Round, hardness = 1f, size = 5f, minSize = 0.3f, smoothing = 0.45f) }
    b(a, "Cel Fill") { copy(tip = TipShape.Round, hardness = 1f, size = 40f, sizePressure = false, smoothing = 0.3f) }
    b(a, "Cel Shadow") { copy(tip = TipShape.Round, hardness = 1f, size = 30f, opacity = 0.5f, sizePressure = false) }
    b(a, "Hard Highlight") { copy(tip = TipShape.Round, hardness = 1f, size = 12f, minSize = 0.1f, glow = true) }
    b(a, "Eye Sparkle") { copy(tip = TipShape.Sparkle, size = 16f, sizePressure = false, spacing = 3f, glow = true) }
    b(a, "Cheek Blush") { copy(tip = TipShape.Round, hardness = 0f, size = 45f, opacity = 0.35f, flow = 0.3f, sizePressure = false) }
    b(a, "Hatch Blush") { copy(tip = TipShape.Flat, roundness = 0.08f, size = 18f, angle = 60f, sizePressure = false, spacing = 0.9f) }
    b(a, "Anime Hair") { copy(tip = TipShape.Round, hardness = 1f, size = 12f, minSize = 0f, pressureGamma = 1.7f, velocityThin = 0.4f, smoothing = 0.65f) }
    b(a, "Soft Gradient") { copy(tip = TipShape.Round, hardness = 0f, size = 150f, flow = 0.12f, sizePressure = false) }
    b(a, "Rim Light") { copy(tip = TipShape.Round, hardness = 0.7f, size = 10f, glow = true, opacityPressure = true) }
    b(a, "Lineart Thick") { copy(tip = TipShape.Round, hardness = 1f, size = 14f, minSize = 0.15f, smoothing = 0.6f) }
    b(a, "Lineart Thin") { copy(tip = TipShape.Round, hardness = 1f, size = 2.5f, minSize = 0.3f, smoothing = 0.6f) }
    b(a, "Gradient Tone") { copy(tip = TipShape.Round, hardness = 0.3f, size = 60f, pattern = TonePattern.Dots, opacityPressure = true, sizePressure = false) }

    // Hair & Fur
    val h = "Hair & Fur"
    b(h, "Hair Strands") { copy(tip = TipShape.Hair, size = 30f, followDirection = true, opacityPressure = true, angleJitter = 0.05f) }
    b(h, "Fine Hair") { copy(tip = TipShape.Hair, size = 18f, followDirection = true, opacity = 0.7f, angleJitter = 0.03f) }
    b(h, "Curly Hair") { copy(tip = TipShape.Hair, size = 25f, followDirection = true, angleJitter = 0.4f, scatter = 0.2f) }
    b(h, "Flyaways") { copy(tip = TipShape.Round, hardness = 0.9f, size = 2f, minSize = 0f, velocityThin = 0.6f, smoothing = 0.7f) }
    b(h, "Short Fur") { copy(tip = TipShape.Hair, size = 22f, angleJitter = 0.25f, scatter = 0.4f, spacing = 0.2f) }
    b(h, "Long Fur") { copy(tip = TipShape.Hair, size = 40f, followDirection = true, angleJitter = 0.15f, sizeJitter = 0.3f) }
    b(h, "Feather Barbs") { copy(tip = TipShape.Rake, size = 30f, followDirection = true, opacity = 0.8f, velocityThin = 0.3f) }
    b(h, "Grass Blades") { copy(tip = TipShape.Hair, size = 45f, angle = 90f, angleJitter = 0.2f, sizeJitter = 0.5f, hueJitter = 0.04f, spacing = 0.3f) }
    b(h, "Beard Stubble") { copy(tip = TipShape.Speckle, size = 30f, flow = 0.5f, opacity = 0.7f) }
    b(h, "Eyelashes") { copy(tip = TipShape.Round, hardness = 1f, size = 4f, minSize = 0f, pressureGamma = 2f, smoothing = 0.5f) }
    b(h, "Hair Shine") { copy(tip = TipShape.Hair, size = 25f, followDirection = true, glow = true, opacity = 0.6f) }
    b(h, "Braid") { copy(tip = TipShape.Leaf, size = 22f, followDirection = true, spacing = 0.55f, sizePressure = false) }
    b(h, "Fluff") { copy(tip = TipShape.Cloud, size = 30f, angleJitter = 1f, scatter = 0.3f, flow = 0.6f) }
    b(h, "Hair Blender") { copy(tip = TipShape.Hair, size = 35f, followDirection = true, mode = BrushMode.Smudge, smudgeStrength = 0.65f) }
    b(h, "Wool") { copy(tip = TipShape.Scale, size = 22f, angleJitter = 1f, scatter = 0.5f, sizeJitter = 0.4f, spacing = 0.4f) }

    // Sky & Atmosphere
    val s = "Sky & Atmosphere"
    b(s, "Cumulus") { copy(tip = TipShape.Cloud, size = 90f, angleJitter = 1f, sizeJitter = 0.4f, flow = 0.6f, spacing = 0.2f) }
    b(s, "Cirrus") { copy(tip = TipShape.Hair, size = 80f, followDirection = true, opacity = 0.4f, flow = 0.5f) }
    b(s, "Storm Cloud") { copy(tip = TipShape.Cloud, size = 110f, opacity = 0.8f, grain = 0.3f, angleJitter = 1f, sizeJitter = 0.3f) }
    b(s, "Fog") { copy(tip = TipShape.Round, hardness = 0f, size = 200f, flow = 0.06f, sizePressure = false) }
    b(s, "Haze") { copy(tip = TipShape.Cloud, size = 150f, opacity = 0.2f, flow = 0.2f, sizePressure = false) }
    b(s, "Stars") { copy(tip = TipShape.Round, hardness = 1f, size = 3f, scatter = 4f, sizeJitter = 0.9f, opacityJitter = 0.7f, spacing = 2.5f, sizePressure = false) }
    b(s, "Starburst") { copy(tip = TipShape.Sparkle, size = 40f, glow = true, spacing = 4f, sizePressure = false) }
    b(s, "Milky Way") { copy(tip = TipShape.Speckle, size = 120f, opacity = 0.5f, flow = 0.4f, glow = true, hueJitter = 0.05f) }
    b(s, "Nebula") { copy(tip = TipShape.Cloud, size = 140f, flow = 0.2f, glow = true, hueJitter = 0.1f, angleJitter = 1f) }
    b(s, "Sun Rays") { copy(tip = TipShape.Flat, roundness = 0.2f, hardness = 0.1f, size = 120f, glow = true, flow = 0.15f, followDirection = true, spacing = 0.025f) }
    b(s, "Snow") { copy(tip = TipShape.Round, hardness = 0.5f, size = 8f, scatter = 3f, sizeJitter = 0.8f, opacityJitter = 0.5f, spacing = 1.5f) }
    b(s, "Snowflakes") { copy(tip = TipShape.Star, size = 16f, scatter = 2.5f, sizeJitter = 0.7f, angleJitter = 1f, spacing = 2f) }
    b(s, "Heavy Rain") { copy(tip = TipShape.Flat, roundness = 0.06f, size = 50f, angle = 80f, scatter = 3f, sizeJitter = 0.5f, opacity = 0.5f, spacing = 0.6f, sizePressure = false) }
    b(s, "Smoke") { copy(tip = TipShape.Cloud, size = 70f, opacity = 0.35f, flow = 0.3f, followDirection = true, mode = BrushMode.Paint, wetMix = 0.3f) }
    b(s, "Aurora") { copy(tip = TipShape.Flat, roundness = 0.15f, hardness = 0f, size = 100f, glow = true, flow = 0.2f, hueJitter = 0.06f, followDirection = true, spacing = 0.025f) }

    // Industrial & Grunge
    val g = "Grunge"
    b(g, "Spray Can") { copy(tip = TipShape.Speckle, size = 50f, flow = 0.3f, scatter = 0.2f, sizePressure = false, opacityPressure = true) }
    b(g, "Spray Drip") { copy(tip = TipShape.Round, hardness = 0.2f, size = 30f, flow = 0.4f, dualTip = TipShape.Speckle, dualScale = 0.5f) }
    b(g, "Rust") { copy(tip = TipShape.Rock, size = 50f, grain = 0.7f, angleJitter = 1f, hueJitter = 0.04f, scatter = 0.3f) }
    b(g, "Concrete") { copy(tip = TipShape.Speckle, size = 80f, grain = 0.8f, grainScale = 1.8f, flow = 0.6f) }
    b(g, "Scratches") { copy(tip = TipShape.Hatch, size = 40f, angleJitter = 1f, scatter = 0.8f, sizeJitter = 0.6f, spacing = 0.9f) }
    b(g, "Grime") { copy(tip = TipShape.Charcoal, size = 70f, grain = 0.85f, opacity = 0.5f, angleJitter = 1f) }
    b(g, "Splatter Heavy") { copy(tip = TipShape.Splatter, size = 90f, angleJitter = 1f, sizeJitter = 0.5f, spacing = 1.4f) }
    b(g, "Stencil") { copy(tip = TipShape.Square, size = 45f, grain = 0.5f, dualTip = TipShape.Speckle, dualScale = 0.9f, sizePressure = false) }
    b(g, "Roller") { copy(tip = TipShape.Flat, roundness = 0.25f, size = 80f, grain = 0.6f, followDirection = true, sizePressure = false, spacing = 0.025f) }
    b(g, "Peeling Paint") { copy(tip = TipShape.Rock, size = 40f, scatter = 0.8f, sizeJitter = 0.6f, angleJitter = 1f, spacing = 0.8f) }
    b(g, "Chipped Edge") { copy(tip = TipShape.Triangle, size = 18f, scatter = 0.5f, sizeJitter = 0.7f, angleJitter = 1f, spacing = 0.5f) }
    b(g, "Dirt") { copy(tip = TipShape.Speckle, size = 60f, scatter = 0.6f, flow = 0.5f, sizeJitter = 0.5f) }
    b(g, "Grunge Eraser") { copy(tip = TipShape.Speckle, size = 70f, mode = BrushMode.Erase, flow = 0.6f, grain = 0.6f) }
    b(g, "Marker Tag") { copy(tip = TipShape.Flat, roundness = 0.35f, size = 22f, angle = 40f, opacity = 0.9f, sizePressure = false) }
    b(g, "Photocopy") { copy(tip = TipShape.Round, hardness = 0.9f, size = 40f, grain = 0.9f, grainScale = 0.6f, sizePressure = false) }

    // Fabric & Surfaces
    val f = "Fabric & Surfaces"
    b(f, "Denim") { copy(tip = TipShape.Round, hardness = 0.7f, size = 50f, sizePressure = false, pattern = TonePattern.DiagonalLines, grain = 0.3f) }
    b(f, "Knit") { copy(tip = TipShape.Leaf, size = 14f, angle = 90f, spacing = 0.7f, sizePressure = false) }
    b(f, "Linen") { copy(tip = TipShape.Round, hardness = 0.8f, size = 55f, sizePressure = false, pattern = TonePattern.Cross, opacity = 0.6f) }
    b(f, "Lace Dots") { copy(tip = TipShape.Round, hardness = 0.8f, size = 50f, sizePressure = false, pattern = TonePattern.FineDots) }
    b(f, "Stitches") { copy(tip = TipShape.Flat, roundness = 0.2f, size = 10f, followDirection = true, spacing = 1.6f, sizePressure = false) }
    b(f, "Leather") { copy(tip = TipShape.Charcoal, size = 60f, grain = 0.55f, grainScale = 0.5f, opacity = 0.7f) }
    b(f, "Wood Grain") { copy(tip = TipShape.Rake, size = 60f, followDirection = true, grain = 0.4f, opacity = 0.8f, hueJitter = 0.02f) }
    b(f, "Stone") { copy(tip = TipShape.Rock, size = 60f, sizeJitter = 0.4f, angleJitter = 1f, grain = 0.5f, spacing = 0.5f) }
    b(f, "Brick") { copy(tip = TipShape.Square, roundness = 0.5f, size = 30f, sizePressure = false, spacing = 1.15f, hueJitter = 0.03f) }
    b(f, "Scales") { copy(tip = TipShape.Scale, size = 20f, spacing = 0.6f, sizePressure = false, followDirection = true) }
    b(f, "Sequins") { copy(tip = TipShape.Round, hardness = 0.9f, size = 8f, scatter = 1f, glow = true, hueJitter = 0.04f, spacing = 0.9f) }
    b(f, "Velvet") { copy(tip = TipShape.Round, hardness = 0f, size = 60f, flow = 0.3f, grain = 0.25f) }
    b(f, "Metal Brushed") { copy(tip = TipShape.Hatch, size = 60f, followDirection = true, opacity = 0.5f, sizePressure = false) }
    b(f, "Paper Texture") { copy(tip = TipShape.Round, hardness = 0.4f, size = 120f, opacity = 0.3f, grain = 0.9f, grainScale = 1.2f, sizePressure = false) }
    b(f, "Cracks") { copy(tip = TipShape.Round, hardness = 1f, size = 3f, minSize = 0f, velocityThin = 0.7f, angleJitter = 0.3f, smoothing = 0f) }

    // Lighting & FX
    val l = "Lighting & FX"
    b(l, "Neon Tube") { copy(tip = TipShape.Round, hardness = 0.9f, size = 10f, glow = true, sizePressure = false, smoothing = 0.6f) }
    b(l, "Soft Glow") { copy(tip = TipShape.Round, hardness = 0f, size = 100f, flow = 0.2f, glow = true) }
    b(l, "Lens Flare") { copy(tip = TipShape.Round, hardness = 0.3f, size = 60f, glow = true, spacing = 2.5f, sizeJitter = 0.8f, hueJitter = 0.05f) }
    b(l, "Bokeh") { copy(tip = TipShape.Round, hardness = 0.85f, size = 50f, opacity = 0.4f, scatter = 2f, sizeJitter = 0.7f, hueJitter = 0.06f, spacing = 1.5f, glow = true) }
    b(l, "Embers") { copy(tip = TipShape.Round, hardness = 0.6f, size = 6f, glow = true, scatter = 2.5f, sizeJitter = 0.8f, opacityJitter = 0.6f, spacing = 1.3f) }
    b(l, "Electric") { copy(tip = TipShape.Round, hardness = 1f, size = 4f, glow = true, scatter = 0.25f, velocityThin = 0.3f, smoothing = 0f) }
    b(l, "Plasma") { copy(tip = TipShape.Cloud, size = 70f, glow = true, flow = 0.3f, hueJitter = 0.15f, angleJitter = 1f) }
    b(l, "God Rays") { copy(tip = TipShape.Flat, roundness = 0.1f, hardness = 0f, size = 140f, glow = true, flow = 0.1f, followDirection = true, sizePressure = false, spacing = 0.025f) }
    b(l, "Halo") { copy(tip = TipShape.Scale, size = 60f, glow = true, spacing = 3f, sizePressure = false) }
    b(l, "Fireflies") { copy(tip = TipShape.Round, hardness = 0.3f, size = 10f, glow = true, scatter = 3f, sizeJitter = 0.6f, spacing = 2f) }
    b(l, "Speed Streak") { copy(tip = TipShape.Flat, roundness = 0.05f, size = 40f, followDirection = true, opacity = 0.6f, velocityThin = 0.5f, spacing = 0.025f) }
    b(l, "Shadow Paint") { copy(tip = TipShape.Round, hardness = 0.2f, size = 70f, opacity = 0.3f, flow = 0.5f) }
    b(l, "Hot Spot") { copy(tip = TipShape.Round, hardness = 0.5f, size = 20f, glow = true, opacityPressure = true) }
    b(l, "Glitter") { copy(tip = TipShape.Speckle, size = 40f, glow = true, hueJitter = 0.1f, flow = 0.7f) }
    b(l, "Hologram") { copy(tip = TipShape.Round, hardness = 0.8f, size = 40f, glow = true, hueJitter = 0.4f, pattern = TonePattern.Lines, sizePressure = false) }
}

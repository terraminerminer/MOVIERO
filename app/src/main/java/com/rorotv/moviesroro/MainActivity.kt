package com.rorotv.moviesroro

import android.content.Context
import android.os.Bundle
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL

enum class TvSection(val title: String) {
    HOME("Inicio"),
    MOVIES("Películas"),
    SERIES("Series"),
    PERU("Cine Peruano"),
    LISTS("Listas M3U/JSON"),
    ACCOUNT("Mi Cuenta")
}

data class MediaItemEntry(
    val id: String,
    val title: String,
    val category: String,
    val region: String,
    val year: Int,
    val audioTag: String,
    val streamUrl: String,
    val isSeries: Boolean = false,
    val episodes: List<Pair<String, String>> = emptyList(),
    val isAdult: Boolean = false
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MoviesRoroTvApp()
        }
    }
}

@Composable
fun MoviesRoroTvApp() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("moviesroro_prefs", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    val config = LocalConfiguration.current
    val screenScale = remember(config.screenWidthDp) {
        (config.screenWidthDp / 960f).coerceIn(0.85f, 1.45f)
    }

    var selectedSection by remember { mutableStateOf(TvSection.HOME) }
    var adultUnlocked by remember { mutableStateOf(prefs.getBoolean("adult_unlocked", false)) }
    var activeStreamUrl by remember { mutableStateOf<String?>(null) }
    var activeTitle by remember { mutableStateOf("") }

    var customItems by remember {
        mutableStateOf(loadSavedItems(prefs))
    }

    val baseCatalog = remember { defaultCatalog() }
    val allItems = remember(baseCatalog, customItems, adultUnlocked) {
        (customItems + baseCatalog).filter { item ->
            if (item.isAdult) adultUnlocked else true
        }
    }

    val bgDark = Color(0xFF0B0B0F)
    val surfaceDark = Color(0xFF15151D)
    val accentRed = Color(0xFFE50914)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = bgDark
    ) {
        if (activeStreamUrl != null) {
            ExoVideoPlayerScreen(
                title = activeTitle,
                streamUrl = activeStreamUrl!!,
                onClose = { activeStreamUrl = null }
            )
        } else {
            Row(modifier = Modifier.fillMaxSize()) {
                LeftSidebarMenu(
                    selectedSection = selectedSection,
                    scale = screenScale,
                    surfaceColor = surfaceDark,
                    accentColor = accentRed,
                    onSelect = { selectedSection = it }
                )

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = (24 * screenScale).dp, vertical = (18 * screenScale).dp)
                ) {
                    when (selectedSection) {
                        TvSection.HOME -> {
                            HomeCatalogView(
                                items = allItems,
                                scale = screenScale,
                                accentColor = accentRed,
                                onPlay = { title, url ->
                                    activeTitle = title
                                    activeStreamUrl = url
                                }
                            )
                        }
                        TvSection.MOVIES -> {
                            FilteredGridView(
                                heading = "Películas del Mundo",
                                items = allItems.filter { !it.isSeries },
                                scale = screenScale,
                                accentColor = accentRed,
                                onPlay = { title, url ->
                                    activeTitle = title
                                    activeStreamUrl = url
                                }
                            )
                        }
                        TvSection.SERIES -> {
                            SeriesCatalogView(
                                seriesList = allItems.filter { it.isSeries },
                                scale = screenScale,
                                accentColor = accentRed,
                                onPlayEpisode = { seriesTitle, epLabel, url ->
                                    activeTitle = "$seriesTitle - $epLabel"
                                    activeStreamUrl = url
                                }
                            )
                        }
                        TvSection.PERU -> {
                            FilteredGridView(
                                heading = "Cine Peruano",
                                items = allItems.filter { it.region.equals("Perú", ignoreCase = true) },
                                scale = screenScale,
                                accentColor = accentRed,
                                onPlay = { title, url ->
                                    activeTitle = title
                                    activeStreamUrl = url
                                }
                            )
                        }
                        TvSection.LISTS -> {
                            PlaylistImporterView(
                                scale = screenScale,
                                accentColor = accentRed,
                                savedCount = customItems.size,
                                onImportUrl = { rawUrl, asSeries, markAdult ->
                                    scope.launch {
                                        val parsed = fetchAndParsePlaylist(rawUrl.trim(), asSeries, markAdult)
                                        if (parsed.isNotEmpty()) {
                                            customItems = parsed + customItems
                                            saveItems(prefs, customItems)
                                        }
                                    }
                                },
                                onClearCustom = {
                                    customItems = emptyList()
                                    saveItems(prefs, emptyList())
                                }
                            )
                        }
                        TvSection.ACCOUNT -> {
                            AccountParentalView(
                                scale = screenScale,
                                accentColor = accentRed,
                                adultUnlocked = adultUnlocked,
                                onToggleAdult = { enable ->
                                    adultUnlocked = enable
                                    prefs.edit().putBoolean("adult_unlocked", enable).apply()
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LeftSidebarMenu(
    selectedSection: TvSection,
    scale: Float,
    surfaceColor: Color,
    accentColor: Color,
    onSelect: (TvSection) -> Unit
) {
    var menuFocused by remember { mutableStateOf(false) }
    val railWidth: Dp = if (menuFocused) (210 * scale).dp else (76 * scale).dp

    Column(
        modifier = Modifier
            .width(railWidth)
            .fillMaxHeight()
            .background(surfaceColor)
            .animateContentSize()
            .onFocusChanged { menuFocused = it.hasFocus }
            .padding(vertical = (20 * scale).dp, horizontal = (10 * scale).dp),
        verticalArrangement = Arrangement.spacedBy((10 * scale).dp)
    ) {
        Text(
            text = if (menuFocused) "moviesRoro" else "mR",
            color = accentColor,
            fontSize = (20 * scale).sp,
            fontWeight = FontWeight.ExtraBold,
            maxLines = 1,
            modifier = Modifier.padding(start = 8.dp, bottom = 12.dp)
        )

        val entries = listOf(
            TvSection.HOME to Icons.Default.Home,
            TvSection.MOVIES to Icons.Default.Movie,
            TvSection.SERIES to Icons.Default.LiveTv,
            TvSection.PERU to Icons.Default.Flag,
            TvSection.LISTS to Icons.Default.PlaylistAdd,
            TvSection.ACCOUNT to Icons.Default.Person
        )

        entries.forEach { (section, icon) ->
            val isSelected = selectedSection == section
            var itemFocused by remember { mutableStateOf(false) }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            itemFocused -> Color.White.copy(alpha = 0.18f)
                            isSelected -> accentColor.copy(alpha = 0.25f)
                            else -> Color.Transparent
                        }
                    )
                    .focusable()
                    .onFocusChanged { itemFocused = it.hasFocus }
                    .clickable { onSelect(section) }
                    .padding(horizontal = 12.dp, vertical = (12 * scale).dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = section.title,
                    tint = if (isSelected || itemFocused) Color.White else Color.LightGray,
                    modifier = Modifier.size((24 * scale).dp)
                )
                if (menuFocused) {
                    Text(
                        text = section.title,
                        color = Color.White,
                        fontSize = (15 * scale).sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun HomeCatalogView(
    items: List<MediaItemEntry>,
    scale: Float,
    accentColor: Color,
    onPlay: (String, String) -> Unit
) {
    val featured = items.firstOrNull()
    val peruItems = items.filter { it.region.equals("Perú", ignoreCase = true) }
    val globalMovies = items.filter { !it.isSeries && !it.region.equals("Perú", ignoreCase = true) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy((22 * scale).dp)
    ) {
        if (featured != null) {
            item {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height((220 * scale).dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color(0xFF23080B), Color(0xFF14141C))
                            )
                        )
                        .padding((24 * scale).dp)
                ) {
                    Column(
                        modifier = Modifier.align(Alignment.CenterStart),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "ESTRENOS EN HD • ${featured.audioTag}",
                            color = accentColor,
                            fontSize = (12 * scale).sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = featured.title,
                            color = Color.White,
                            fontSize = (28 * scale).sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Text(
                            text = "${featured.region} • ${featured.year} • ${featured.category}",
                            color = Color.LightGray,
                            fontSize = (14 * scale).sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        TvFocusableButton(
                            text = "Reproducir ahora",
                            scale = scale,
                            containerColor = accentColor,
                            onClick = { onPlay(featured.title, featured.streamUrl) }
                        )
                    }
                }
            }
        }

        if (globalMovies.isNotEmpty()) {
            item {
                MediaRowSection(
                    title = "Películas Globales",
                    items = globalMovies,
                    scale = scale,
                    onClickItem = { onPlay(it.title, it.streamUrl) }
                )
            }
        }

        if (peruItems.isNotEmpty()) {
            item {
                MediaRowSection(
                    title = "Cine Peruano",
                    items = peruItems,
                    scale = scale,
                    onClickItem = { onPlay(it.title, it.streamUrl) }
                )
            }
        }
    }
}

@Composable
fun MediaRowSection(
    title: String,
    items: List<MediaItemEntry>,
    scale: Float,
    onClickItem: (MediaItemEntry) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy((10 * scale).dp)) {
        Text(
            text = title,
            color = Color.White,
            fontSize = (19 * scale).sp,
            fontWeight = FontWeight.Bold
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy((14 * scale).dp)) {
            items(items, key = { it.id }) { item ->
                MediaTvCard(item = item, scale = scale, onClick = { onClickItem(item) })
            }
        }
    }
}

@Composable
fun FilteredGridView(
    heading: String,
    items: List<MediaItemEntry>,
    scale: Float,
    accentColor: Color,
    onPlay: (String, String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy((14 * scale).dp)) {
        Text(
            text = heading,
            color = Color.White,
            fontSize = (22 * scale).sp,
            fontWeight = FontWeight.Bold
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy((14 * scale).dp)) {
            items(items, key = { it.id }) { item ->
                MediaTvCard(item = item, scale = scale, onClick = { onPlay(item.title, item.streamUrl) })
            }
        }
    }
}

@Composable
fun SeriesCatalogView(
    seriesList: List<MediaItemEntry>,
    scale: Float,
    accentColor: Color,
    onPlayEpisode: (String, String, String) -> Unit
) {
    var selectedSeries by remember(seriesList) { mutableStateOf(seriesList.firstOrNull()) }

    Column(verticalArrangement = Arrangement.spacedBy((16 * scale).dp)) {
        Text(
            text = "Series",
            color = Color.White,
            fontSize = (22 * scale).sp,
            fontWeight = FontWeight.Bold
        )

        LazyRow(horizontalArrangement = Arrangement.spacedBy((12 * scale).dp)) {
            items(seriesList, key = { it.id }) { series ->
                MediaTvCard(
                    item = series,
                    scale = scale,
                    onClick = { selectedSeries = series }
                )
            }
        }

        selectedSeries?.let { series ->
            Text(
                text = "Episodios de ${series.title}",
                color = accentColor,
                fontSize = (17 * scale).sp,
                fontWeight = FontWeight.SemiBold
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy((12 * scale).dp)) {
                items(series.episodes) { (epName, epUrl) ->
                    TvFocusableButton(
                        text = epName,
                        scale = scale,
                        containerColor = Color(0xFF22222E),
                        onClick = { onPlayEpisode(series.title, epName, epUrl) }
                    )
                }
            }
        }
    }
}

@Composable
fun MediaTvCard(
    item: MediaItemEntry,
    scale: Float,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .width((190 * scale).dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xFF1B1B24))
            .focusable()
            .onFocusChanged { focused = it.hasFocus }
            .clickable { onClick() }
            .padding((12 * scale).dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height((105 * scale).dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (focused) Color(0xFF3A1216) else Color(0xFF262633)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = item.region.uppercase(),
                color = Color.White,
                fontSize = (13 * scale).sp,
                fontWeight = FontWeight.Bold
            )
        }
        Text(
            text = item.title,
            color = Color.White,
            fontSize = (15 * scale).sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${item.audioTag} • ${item.year}",
            color = Color.Gray,
            fontSize = (12 * scale).sp,
            maxLines = 1
        )
    }
}

@Composable
fun PlaylistImporterView(
    scale: Float,
    accentColor: Color,
    savedCount: Int,
    onImportUrl: (String, Boolean, Boolean) -> Unit,
    onClearCustom: () -> Unit
) {
    var urlInput by remember { mutableStateOf("") }
    var asSeries by remember { mutableStateOf(false) }
    var markAdult by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf("Títulos importados guardados: $savedCount") }

    Column(
        modifier = Modifier.fillMaxWidth(0.85f),
        verticalArrangement = Arrangement.spacedBy((14 * scale).dp)
    ) {
        Text(
            text = "Importar Lista M3U / M3U8 / JSON",
            color = Color.White,
            fontSize = (22 * scale).sp,
            fontWeight = FontWeight.Bold
        )

        OutlinedTextField(
            value = urlInput,
            onValueChange = { urlInput = it },
            label = { Text("URL de lista .m3u, .m3u8 o .json", color = Color.LightGray) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = accentColor,
                unfocusedBorderColor = Color.Gray
            )
        )

        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { asSeries = !asSeries }
            ) {
                Checkbox(checked = asSeries, onCheckedChange = { asSeries = it })
                Text("Agrupar como Serie", color = Color.White, fontSize = (14 * scale).sp)
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.clickable { markAdult = !markAdult }
            ) {
                Checkbox(checked = markAdult, onCheckedChange = { markAdult = it })
                Text("Marcar como +18", color = Color.White, fontSize = (14 * scale).sp)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TvFocusableButton(
                text = "Importar y guardar",
                scale = scale,
                containerColor = accentColor,
                onClick = {
                    if (urlInput.isNotBlank()) {
                        onImportUrl(urlInput, asSeries, markAdult)
                        statusMessage = "Sincronizando lista desde enlace..."
                    } else {
                        statusMessage = "Ingresa un enlace válido primero."
                    }
                }
            )
            TvFocusableButton(
                text = "Limpiar importados",
                scale = scale,
                containerColor = Color(0xFF282834),
                onClick = {
                    onClearCustom()
                    statusMessage = "Lista personalizada limpiada."
                }
            )
        }

        Text(
            text = statusMessage,
            color = Color.LightGray,
            fontSize = (14 * scale).sp
        )
    }
}

@Composable
fun AccountParentalView(
    scale: Float,
    accentColor: Color,
    adultUnlocked: Boolean,
    onToggleAdult: (Boolean) -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    var message by remember {
        mutableStateOf(
            if (adultUnlocked) "Contenido +18 activo en este dispositivo."
            else "Contenido +18 oculto por defecto. PIN predeterminado: 1234"
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth(0.75f),
        verticalArrangement = Arrangement.spacedBy((14 * scale).dp)
    ) {
        Text(
            text = "Mi Cuenta",
            color = Color.White,
            fontSize = (22 * scale).sp,
            fontWeight = FontWeight.Bold
        )

        OutlinedTextField(
            value = pinInput,
            onValueChange = { pinInput = it },
            label = { Text("PIN parental (1234)", color = Color.LightGray) },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = accentColor,
                unfocusedBorderColor = Color.Gray
            )
        )

        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            TvFocusableButton(
                text = if (adultUnlocked) "Ocultar +18" else "Activar +18",
                scale = scale,
                containerColor = accentColor,
                onClick = {
                    if (adultUnlocked) {
                        onToggleAdult(false)
                        pinInput = ""
                        message = "Contenido +18 ocultado nuevamente."
                    } else if (pinInput == "1234") {
                        onToggleAdult(true)
                        pinInput = ""
                        message = "Contenido +18 activado."
                    } else {
                        message = "PIN incorrecto. Usa 1234."
                    }
                }
            )
        }

        Text(text = message, color = Color.LightGray, fontSize = (14 * scale).sp)
    }
}

@Composable
fun TvFocusableButton(
    text: String,
    scale: Float,
    containerColor: Color,
    onClick: () -> Unit
) {
    var focused by remember { mutableStateOf(false) }
    val fontSize: TextUnit = (14 * scale).sp

    Button(
        onClick = onClick,
        colors = ButtonDefaults.buttonColors(containerColor = containerColor),
        border = if (focused) BorderStroke(2.dp, Color.White) else null,
        modifier = Modifier
            .focusable()
            .onFocusChanged { focused = it.hasFocus }
    ) {
        Text(text = text, color = Color.White, fontSize = fontSize)
    }
}

@Composable
fun ExoVideoPlayerScreen(
    title: String,
    streamUrl: String,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val exoPlayer = remember(streamUrl) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(streamUrl))
            prepare()
            playWhenReady = true
        }
    }

    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    layoutParams = FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                }
            },
            modifier = Modifier.fillMaxSize()
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(text = title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            TvFocusableButton(
                text = "Volver",
                scale = 1f,
                containerColor = Color(0xFFE50914),
                onClick = onClose
            )
        }
    }
}

private fun defaultCatalog(): List<MediaItemEntry> = listOf(
    MediaItemEntry(
        id = "pe-1",
        title = "Chavín de Huántar: El Rescate",
        category = "Acción / Drama",
        region = "Perú",
        year = 2025,
        audioTag = "Español HD",
        streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/BigBuckBunny.mp4"
    ),
    MediaItemEntry(
        id = "pe-2",
        title = "Crónicas de los Andes",
        category = "Aventura",
        region = "Perú",
        year = 2026,
        audioTag = "Español HD",
        streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ElephantsDream.mp4"
    ),
    MediaItemEntry(
        id = "gl-1",
        title = "Horizonte Estelar",
        category = "Ciencia Ficción",
        region = "Hollywood",
        year = 2026,
        audioTag = "Latino / Sub HD",
        streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerBlazes.mp4"
    ),
    MediaItemEntry(
        id = "ser-1",
        title = "Dinastía del Sur",
        category = "Drama / Serie",
        region = "Latinoamérica",
        year = 2026,
        audioTag = "Latino HD",
        streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4",
        isSeries = true,
        episodes = listOf(
            "T1 • Ep. 1" to "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerEscapes.mp4",
            "T1 • Ep. 2" to "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerFun.mp4"
        )
    ),
    MediaItemEntry(
        id = "adult-1",
        title = "Noche Privada (+18)",
        category = "Adultos +18",
        region = "Global",
        year = 2026,
        audioTag = "HD",
        streamUrl = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/ForBiggerJoy.mp4",
        isAdult = true
    )
)

private suspend fun fetchAndParsePlaylist(
    rawUrl: String,
    asSeries: Boolean,
    markAdult: Boolean
): List<MediaItemEntry> = withContext(Dispatchers.IO) {
    try {
        val text = URL(rawUrl).readText()
        if (text.trimStart().startsWith("[") || text.trimStart().startsWith("{")) {
            parseJsonPlaylist(text, asSeries, markAdult)
        } else {
            parseM3uPlaylist(text, asSeries, markAdult)
        }
    } catch (_: Exception) {
        emptyList()
    }
}

private fun parseM3uPlaylist(content: String, asSeries: Boolean, markAdult: Boolean): List<MediaItemEntry> {
    val lines = content.lines().map { it.trim() }.filter { it.isNotEmpty() }
    val entries = mutableListOf<Pair<String, String>>()
    var currentTitle = "Stream Importado"

    for (line in lines) {
        if (line.startsWith("#EXTINF:")) {
            currentTitle = line.substringAfter(",", "Stream Importado").trim()
        } else if (!line.startsWith("#")) {
            entries.add(currentTitle to line)
            currentTitle = "Stream Importado"
        }
    }

    if (entries.isEmpty()) return emptyList()

    return if (asSeries) {
        listOf(
            MediaItemEntry(
                id = "m3u-series-${System.currentTimeMillis()}",
                title = entries.first().first.substringBefore(" - "),
                category = "Serie Importada",
                region = "Lista M3U",
                year = 2026,
                audioTag = "Stream HD",
                streamUrl = entries.first().second,
                isSeries = true,
                episodes = entries,
                isAdult = markAdult
            )
        )
    } else {
        entries.mapIndexed { idx, (title, url) ->
            MediaItemEntry(
                id = "m3u-${System.currentTimeMillis()}-$idx",
                title = title,
                category = "Lista M3U",
                region = "Importado",
                year = 2026,
                audioTag = "Stream HD",
                streamUrl = url,
                isAdult = markAdult
            )
        }
    }
}

private fun parseJsonPlaylist(content: String, asSeries: Boolean, markAdult: Boolean): List<MediaItemEntry> {
    val array = if (content.trimStart().startsWith("[")) {
        JSONArray(content)
    } else {
        JSONObject(content).optJSONArray("items") ?: JSONArray()
    }

    val result = mutableListOf<MediaItemEntry>()
    for (i in 0 until array.length()) {
        val obj = array.optJSONObject(i) ?: continue
        val title = obj.optString("title", "Título ${i + 1}")
        val url = obj.optString("url", "")
        if (url.isBlank()) continue
        result.add(
            MediaItemEntry(
                id = "json-${System.currentTimeMillis()}-$i",
                title = title,
                category = obj.optString("category", if (asSeries) "Serie JSON" else "Película JSON"),
                region = obj.optString("region", "Lista JSON"),
                year = obj.optInt("year", 2026),
                audioTag = obj.optString("audio", "HD"),
                streamUrl = url,
                isSeries = asSeries,
                episodes = if (asSeries) listOf("Episodio 1" to url) else emptyList(),
                isAdult = markAdult || obj.optBoolean("adult", false)
            )
        )
    }
    return result
}

private fun saveItems(prefs: android.content.SharedPreferences, items: List<MediaItemEntry>) {
    val arr = JSONArray()
    items.forEach { item ->
        val obj = JSONObject().apply {
            put("id", item.id)
            put("title", item.title)
            put("category", item.category)
            put("region", item.region)
            put("year", item.year)
            put("audioTag", item.audioTag)
            put("streamUrl", item.streamUrl)
            put("isSeries", item.isSeries)
            put("isAdult", item.isAdult)
            val epArr = JSONArray()
            item.episodes.forEach { (epName, epUrl) ->
                epArr.put(JSONObject().apply {
                    put("name", epName)
                    put("url", epUrl)
                })
            }
            put("episodes", epArr)
        }
        arr.put(obj)
    }
    prefs.edit().putString("custom_items_json", arr.toString()).apply()
}

private fun loadSavedItems(prefs: android.content.SharedPreferences): List<MediaItemEntry> {
    val raw = prefs.getString("custom_items_json", null) ?: return emptyList()
    return try {
        val arr = JSONArray(raw)
        val list = mutableListOf<MediaItemEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val epArr = obj.optJSONArray("episodes") ?: JSONArray()
            val eps = mutableListOf<Pair<String, String>>()
            for (j in 0 until epArr.length()) {
                val epObj = epArr.getJSONObject(j)
                eps.add(epObj.optString("name", "Ep") to epObj.optString("url", ""))
            }
            list.add(
                MediaItemEntry(
                    id = obj.optString("id", "saved-$i"),
                    title = obj.optString("title", "Sin título"),
                    category = obj.optString("category", "Importado"),
                    region = obj.optString("region", "Lista"),
                    year = obj.optInt("year", 2026),
                    audioTag = obj.optString("audioTag", "HD"),
                    streamUrl = obj.optString("streamUrl", ""),
                    isSeries = obj.optBoolean("isSeries", false),
                    episodes = eps,
                    isAdult = obj.optBoolean("isAdult", false)
                )
            )
        }
        list
    } catch (_: Exception) {
        emptyList()
    }
}

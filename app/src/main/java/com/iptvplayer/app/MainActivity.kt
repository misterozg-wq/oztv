package com.iptvplayer.app

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.*
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var grid: RecyclerView
    private lateinit var btnCategory: Button
    private lateinit var progress: ProgressBar
    private lateinit var tvEmpty: TextView
    private lateinit var search: EditText

    // Mode TV / box (grand ecran) : barre laterale facon IBO.
    private var isWide = false
    private lateinit var sidePanel: LinearLayout
    private lateinit var sideCats: LinearLayout
    private lateinit var sideLive: Button
    private lateinit var sideMovies: Button
    private lateinit var sideSeries: Button
    private lateinit var tabRow: View
    private lateinit var catButtonRow: View
    private lateinit var tabLive: Button
    private lateinit var tabMovies: Button
    private lateinit var tabSeries: Button
    private val sideButtons = ArrayList<Button>()

    private val adapter = ItemAdapter { onItemClick(it) }
    private var current = Kind.LIVE
    private var categories: List<Category> = emptyList()
    private var allItems: List<Item> = emptyList()
    private var displayed: List<Item> = emptyList()
    private var selectedCat = ""

    private val adultCatIds = HashSet<String>()
    private var adultUnlocked = false

    private val isXtream by lazy { Prefs.type(this) == Prefs.TYPE_XTREAM }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (resources.configuration.screenWidthDp >= 600) {
            // TV / box : format paysage.
            requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        }
        setContentView(R.layout.activity_main)

        grid = findViewById(R.id.grid)
        btnCategory = findViewById(R.id.btnCategory)
        btnCategory.setOnClickListener { showCategoryPicker() }
        progress = findViewById(R.id.progress)
        tvEmpty = findViewById(R.id.tvEmpty)
        search = findViewById(R.id.etSearch)

        isWide = resources.configuration.screenWidthDp >= 600
        sidePanel = findViewById(R.id.sidePanel)
        sideCats = findViewById(R.id.sideCats)
        sideLive = findViewById(R.id.sideLive)
        sideMovies = findViewById(R.id.sideMovies)
        sideSeries = findViewById(R.id.sideSeries)
        tabRow = findViewById(R.id.tabRow)
        catButtonRow = findViewById(R.id.catButtonRow)

        grid.layoutManager = GridLayoutManager(this, spanForScreen())
        grid.adapter = adapter

        tabLive = findViewById(R.id.tabLive)
        tabMovies = findViewById(R.id.tabMovies)
        tabSeries = findViewById(R.id.tabSeries)

        if (isWide) {
            // TV / box : barre laterale (sections + groupes), on masque les onglets et le bouton Groupe du haut.
            sidePanel.visibility = View.VISIBLE
            tabRow.visibility = View.GONE
            catButtonRow.visibility = View.GONE
            sideLive.setOnClickListener { switchTab(Kind.LIVE) }
            sideMovies.setOnClickListener { switchTab(Kind.VOD) }
            sideSeries.setOnClickListener { switchTab(Kind.SERIES) }
        }

        if (!isXtream) {
            tabMovies.visibility = View.GONE
            tabSeries.visibility = View.GONE
            sideMovies.visibility = View.GONE
            sideSeries.visibility = View.GONE
        }

        tabLive.setOnClickListener { switchTab(Kind.LIVE) }
        tabMovies.setOnClickListener { switchTab(Kind.VOD) }
        tabSeries.setOnClickListener { switchTab(Kind.SERIES) }

        findViewById<ImageButton>(R.id.btnLogout).setOnClickListener {
            Prefs.logout(this)
            startActivity(Intent(this, LoginActivity::class.java))
            finish()
        }

        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = applyFilter()
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        // Recherche masquée par défaut : la loupe l'affiche/masque pour libérer de la place
        findViewById<ImageButton>(R.id.btnSearch).setOnClickListener {
            if (search.visibility == View.VISIBLE) {
                search.setText("")
                search.visibility = View.GONE
            } else {
                search.visibility = View.VISIBLE
                search.requestFocus()
            }
        }

        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener { changePinDialog() }

        // Bouton Mise a jour : relit dns.json (serveur a jour) puis recharge les listes.
        findViewById<ImageButton>(R.id.btnRefresh).setOnClickListener { refreshNow() }

        switchTab(Kind.LIVE)
    }

    private fun isAdult(name: String): Boolean {
        val n = name.lowercase()
        return listOf("adult", "adulte", "xxx", "+18", "18+", "porn", "sexe", "sex ", "brazzers")
            .any { n.contains(it) }
    }

    /** Demande le code parental ; appelle [onOk] si correct. */
    private fun askPin(onOk: () -> Unit) {
        val input = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Code (défaut 0000)"
        }
        AlertDialog.Builder(this)
            .setTitle("Contenu adulte — code parental")
            .setView(input)
            .setPositiveButton("Valider") { _, _ ->
                if (input.text.toString() == Prefs.pin(this)) onOk()
                else Toast.makeText(this, "Code incorrect", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun changePinDialog() {
        val current = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
            hint = "Code actuel (défaut 0000)"
        }
        AlertDialog.Builder(this)
            .setTitle("Code parental")
            .setView(current)
            .setPositiveButton("Continuer") { _, _ ->
                if (current.text.toString() != Prefs.pin(this)) {
                    Toast.makeText(this, "Code actuel incorrect", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val neu = EditText(this).apply {
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
                    hint = "Nouveau code (4 chiffres)"
                }
                AlertDialog.Builder(this)
                    .setTitle("Nouveau code parental")
                    .setView(neu)
                    .setPositiveButton("Enregistrer") { _, _ ->
                        val v = neu.text.toString()
                        if (v.length in 4..8) {
                            Prefs.setPin(this, v)
                            adultUnlocked = false
                            Toast.makeText(this, "Code enregistré", Toast.LENGTH_SHORT).show()
                        } else Toast.makeText(this, "4 à 8 chiffres", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Annuler", null)
                    .show()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** Nombre de colonnes calculé d'après la largeur réelle (plus de chaînes en paysage). */
    private fun spanForScreen(): Int {
        val dp = resources.configuration.screenWidthDp
        return (dp / 105).coerceIn(3, 8)
    }

    /** Retire l'adresse du serveur des messages d'erreur affiches. */
    private fun sansHost(s: String?): String =
        (s ?: "").replace(Prefs.host(this), "serveur").replace(Prefs.DEFAULT_HOST, "serveur")

    private fun switchTab(kind: Kind) {
        current = kind
        selectedCat = ""
        search.setText("")
        updateSectionStyles()
        loadCurrent()
    }

    /** Met en evidence l'onglet / le bouton lateral de la section active. */
    private fun updateSectionStyles() {
        val active = R.drawable.tab_active_bg
        val normal = R.drawable.chip_bg
        tabLive.setBackgroundResource(if (current == Kind.LIVE) active else normal)
        tabMovies.setBackgroundResource(if (current == Kind.VOD) active else normal)
        tabSeries.setBackgroundResource(if (current == Kind.SERIES) active else normal)
        if (isWide) {
            sideLive.setBackgroundResource(if (current == Kind.LIVE) active else normal)
            sideMovies.setBackgroundResource(if (current == Kind.VOD) active else normal)
            sideSeries.setBackgroundResource(if (current == Kind.SERIES) active else normal)
        }
    }

    /** Bouton Mise a jour : relit dns.json puis recharge les listes avec le serveur a jour. */
    private fun refreshNow() {
        Toast.makeText(this, "Mise à jour…", Toast.LENGTH_SHORT).show()
        loadCurrent(true)
    }

    private fun loadCurrent(announce: Boolean = false) {
        progress.visibility = View.VISIBLE
        tvEmpty.visibility = View.GONE
        adapter.submit(emptyList())
        lifecycleScope.launch {
            try {
                val (cats, items) = withContext(Dispatchers.IO) {
                    // A chaque chargement (et au demarrage) : relit dns.json pour prendre le DNS a jour.
                    if (isXtream) DnsResolver.refreshHost(this@MainActivity)
                    fetch()
                }
                categories = cats
                allItems = items
                computeAdultCategories()
                applyFilter()
                // TV / box : place le focus sur la premiere carte pour la telecommande.
                grid.post { grid.getChildAt(0)?.requestFocus() }
                if (announce) Toast.makeText(this@MainActivity,
                    "À jour ✓", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                tvEmpty.text = "Erreur : " + sansHost(e.message)
                tvEmpty.visibility = View.VISIBLE
            } finally {
                progress.visibility = View.GONE
            }
        }
    }

    private fun fetch(): Pair<List<Category>, List<Item>> {
        if (!isXtream) {
            val r = M3uParser(this).load()
            return r.categories to r.items
        }
        val api = XtreamApi(this)
        return when (current) {
            Kind.LIVE -> api.liveCategories() to api.liveStreams("")
            Kind.VOD -> api.vodCategories() to api.vodStreams("")
            Kind.SERIES -> api.seriesCategories() to api.seriesList("")
        }
    }

    private fun computeAdultCategories() {
        adultCatIds.clear()
        categories.forEach { cat ->
            if (cat.id.isNotEmpty() && isAdult(cat.name)) adultCatIds.add(cat.id)
        }
        updateCategoryButton()
        rebuildSideCats()
    }

    private fun updateCategoryButton() {
        val cur = categories.firstOrNull { it.id == selectedCat }
        val label = if (cur == null) "Tous les groupes" else cur.name.trim()
        btnCategory.text = "Groupe : $label   ▾"
    }

    /** Selecteur de groupe : un grand bouton ouvre la liste complete (doigt ou telecommande). */
    private fun showCategoryPicker() {
        if (categories.isEmpty()) return
        val labels = categories.map { if (it.id in adultCatIds) "🔒 " + it.name else it.name }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Choisir un groupe")
            .setItems(labels) { _, which -> selectCategory(categories[which]) }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** TV / box : la liste des groupes dans la barre laterale (un appui = filtre). */
    private fun rebuildSideCats() {
        if (!isWide) return
        sideCats.removeAllViews()
        sideButtons.clear()
        val rowH = (46 * resources.displayMetrics.density).toInt()
        categories.forEach { cat ->
            val b = Button(this).apply {
                text = if (cat.id in adultCatIds) "🔒 ${cat.name}" else cat.name
                isAllCaps = false
                textSize = 14f
                gravity = android.view.Gravity.START or android.view.Gravity.CENTER_VERTICAL
                setPadding(28, 0, 20, 0)
                minHeight = 0
                minimumHeight = 0
                setBackgroundResource(R.drawable.chip_bg)
                setTextColor(androidx.core.content.ContextCompat.getColor(this@MainActivity, R.color.text))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, rowH)
                setOnClickListener { selectCategory(cat) }
            }
            sideButtons.add(b)
            sideCats.addView(b)
        }
        updateSideMarks()
    }

    private fun selectCategory(cat: Category) {
        if (cat.id in adultCatIds && !adultUnlocked) {
            askPin {
                adultUnlocked = true
                selectedCat = cat.id
                applyFilter()
                updateCategoryButton()
                updateSideMarks()
            }
        } else {
            selectedCat = cat.id
            applyFilter()
            updateCategoryButton()
            updateSideMarks()
        }
    }

    private fun updateSideMarks() {
        if (!isWide) return
        for (i in sideButtons.indices) {
            val cat = categories.getOrNull(i) ?: break
            val base = if (cat.id in adultCatIds) "🔒 " + cat.name else cat.name
            sideButtons[i].text = if (cat.id == selectedCat) "▶ " + base else base
        }
    }

    private fun applyFilter() {
        val q = search.text.toString().trim().lowercase()
        var list = allItems
        // Masque le contenu adulte tant que le code n'a pas été saisi
        if (!adultUnlocked) list = list.filter { it.categoryId !in adultCatIds }
        if (selectedCat.isNotEmpty()) list = list.filter { it.categoryId == selectedCat }
        if (q.isNotEmpty()) list = list.filter { it.name.lowercase().contains(q) }
        displayed = list
        adapter.submit(list)
        tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        if (list.isEmpty()) tvEmpty.text = "Aucun résultat"
    }

    private fun onItemClick(item: Item) {
        if (item.kind == Kind.SERIES) {
            openSeries(item)
        } else {
            // Zapping : toute la catégorie affichée devient la file de lecture
            val queue = displayed.filter { it.streamUrl != null }
            Playlist.items = queue
            Playlist.index = queue.indexOf(item).coerceAtLeast(0)
            startActivity(Intent(this, PlayerActivity::class.java))
        }
    }

    private fun openSeries(item: Item) {
        progress.visibility = View.VISIBLE
        lifecycleScope.launch {
            val eps = try {
                withContext(Dispatchers.IO) { XtreamApi(this@MainActivity).episodes(item.seriesId!!) }
            } catch (e: Exception) { emptyList() }
            progress.visibility = View.GONE
            if (eps.isEmpty()) {
                Toast.makeText(this@MainActivity, "Aucun épisode trouvé", Toast.LENGTH_SHORT).show()
                return@launch
            }
            val labels = eps.map { "S${it.season} · ${it.title}" }.toTypedArray()
            AlertDialog.Builder(this@MainActivity)
                .setTitle(item.name)
                .setItems(labels) { _, which ->
                    val queue = eps.map {
                        Item(it.id, "${item.name} · S${it.season} ${it.title}", item.logo,
                            Kind.VOD, null, streamUrl = it.url)
                    }
                    Playlist.items = queue
                    Playlist.index = which
                    startActivity(Intent(this@MainActivity, PlayerActivity::class.java))
                }
                .show()
        }
    }
}

package com.xiaoxing.mocklocation

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.card.MaterialCardView
import com.xiaoxing.mocklocation.databinding.ActivityMainBinding
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var presets: MutableList<LocationPreset> = mutableListOf()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val fineGranted = results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (fineGranted) {
            startMockingFromInputs()
        } else {
            Toast.makeText(this, "需要定位权限才能启动虚拟定位服务", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        presets = PresetStore.load(this)
        renderPresets()
        setupListeners()
        refreshStatusUi()

        MockLocationService.onStatusChanged = {
            refreshStatusUi()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatusUi()
    }

    override fun onDestroy() {
        MockLocationService.onStatusChanged = null
        super.onDestroy()
    }

    private fun setupListeners() {
        binding.btnDevSettings.setOnClickListener {
            openDeveloperSettings()
        }

        binding.btnOpenPicker.setOnClickListener {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://lbs.amap.com/tools/picker"))
            try {
                startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(this, "未找到可用的浏览器", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnParse.setOnClickListener {
            val raw = binding.etQuickPaste.text?.toString().orEmpty()
            val parsed = CoordConverter.parseLatLon(raw)
            if (parsed == null) {
                Toast.makeText(this, "格式无法识别，请输入例如 116.397499,39.908722", Toast.LENGTH_SHORT).show()
            } else {
                binding.etLat.setText(String.format(Locale.US, "%.6f", parsed.first))
                binding.etLon.setText(String.format(Locale.US, "%.6f", parsed.second))
                Toast.makeText(this, "已自动识别并填入经纬度", Toast.LENGTH_SHORT).show()
            }
        }

        binding.btnToggleMock.setOnClickListener {
            if (MockLocationService.isRunning) {
                stopMocking()
            } else {
                requestPermissionsAndStart()
            }
        }

        binding.btnSavePreset.setOnClickListener {
            val coords = readInputCoords() ?: return@setOnClickListener
            showSavePresetDialog(coords.first, coords.second, binding.rbGcj02.isChecked)
        }
    }

    private fun requestPermissionsAndStart() {
        val needed = mutableListOf<String>()
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.ACCESS_FINE_LOCATION)
            needed.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (needed.isNotEmpty()) {
            permissionLauncher.launch(needed.toTypedArray())
        } else {
            startMockingFromInputs()
        }
    }

    private fun readInputCoords(): Pair<Double, Double>? {
        val lat = binding.etLat.text?.toString()?.trim()?.toDoubleOrNull()
        val lon = binding.etLon.text?.toString()?.trim()?.toDoubleOrNull()
        if (lat == null || lon == null || lat !in -90.0..90.0 || lon !in -180.0..180.0) {
            Toast.makeText(this, "请输入有效的纬度和经度", Toast.LENGTH_SHORT).show()
            return null
        }
        return Pair(lat, lon)
    }

    private fun startMockingFromInputs() {
        val coords = readInputCoords() ?: return
        val intent = Intent(this, MockLocationService::class.java).apply {
            action = MockLocationService.ACTION_START
            putExtra(MockLocationService.EXTRA_LAT, coords.first)
            putExtra(MockLocationService.EXTRA_LON, coords.second)
            putExtra(MockLocationService.EXTRA_IS_GCJ02, binding.rbGcj02.isChecked)
            putExtra(MockLocationService.EXTRA_JITTER, binding.switchJitter.isChecked)
        }
        ContextCompat.startForegroundService(this, intent)
    }

    private fun stopMocking() {
        val intent = Intent(this, MockLocationService::class.java).apply {
            action = MockLocationService.ACTION_STOP
        }
        startService(intent)
    }

    private fun refreshStatusUi() {
        val running = MockLocationService.isRunning
        val err = MockLocationService.lastError

        if (running) {
            binding.tvStatus.text = "当前状态：模拟定位运行中"
            binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_running))
            val tag = if (MockLocationService.activeIsGcj02) "GCJ-02" else "WGS-84"
            binding.tvStatusDetail.text = String.format(
                Locale.US,
                "目标坐标：%.6f, %.6f（%s）\n现在可以切到微信小程序重新获取定位。",
                MockLocationService.activeDisplayLat,
                MockLocationService.activeDisplayLon,
                tag
            )
            binding.btnToggleMock.text = "停止模拟定位"
            binding.btnToggleMock.setBackgroundColor(ContextCompat.getColor(this, R.color.danger))
        } else {
            binding.tvStatus.text = "当前状态：未开启"
            binding.tvStatus.setTextColor(ContextCompat.getColor(this, R.color.status_stopped))
            binding.tvStatusDetail.text = err
                ?: "首次使用请先在系统「开发者选项 → 选择模拟位置信息应用」中选中本应用。"
            binding.btnToggleMock.text = "开始模拟定位"
            binding.btnToggleMock.setBackgroundColor(ContextCompat.getColor(this, R.color.primary))
        }
    }

    private fun showSavePresetDialog(lat: Double, lon: Double, isGcj02: Boolean) {
        val input = EditText(this).apply {
            hint = "例如：公司、测试门店"
            setPadding(48, 32, 48, 32)
        }
        AlertDialog.Builder(this)
            .setTitle("收藏当前位置")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val name = input.text?.toString()?.trim().orEmpty().ifEmpty { "自定义位置" }
                presets.add(0, LocationPreset(name, lat, lon, isGcj02))
                PresetStore.save(this, presets)
                renderPresets()
                Toast.makeText(this, "已收藏「$name」", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun renderPresets() {
        val container = binding.llPresetsContainer
        container.removeAllViews()

        if (presets.isEmpty()) {
            val emptyTv = TextView(this).apply {
                text = "暂无收藏位置，输入坐标后可点击「收藏位置」保存。"
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
                textSize = 13f
            }
            container.addView(emptyTv)
            return
        }

        val density = resources.displayMetrics.density
        presets.forEachIndexed { index, preset ->
            val card = MaterialCardView(this).apply {
                radius = 12 * density
                cardElevation = 0f
                setCardBackgroundColor(ContextCompat.getColor(this@MainActivity, R.color.surface_bg))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (8 * density).toInt()
                }
            }

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_VERTICAL
                val pad = (12 * density).toInt()
                setPadding(pad, pad, pad, pad)
            }

            val titleTv = TextView(this).apply {
                text = preset.name
                textSize = 15f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_primary))
                paint.isFakeBoldText = true
            }

            val tag = if (preset.isGcj02) "GCJ-02" else "WGS-84"
            val subTv = TextView(this).apply {
                text = String.format(Locale.US, "%.6f, %.6f  [%s]", preset.lat, preset.lon, tag)
                textSize = 12f
                setTextColor(ContextCompat.getColor(this@MainActivity, R.color.text_secondary))
            }

            row.addView(titleTv)
            row.addView(subTv)
            card.addView(row)

            card.setOnClickListener {
                binding.etLat.setText(String.format(Locale.US, "%.6f", preset.lat))
                binding.etLon.setText(String.format(Locale.US, "%.6f", preset.lon))
                if (preset.isGcj02) {
                    binding.rbGcj02.isChecked = true
                } else {
                    binding.rbWgs84.isChecked = true
                }
                Toast.makeText(this, "已填入「${preset.name}」", Toast.LENGTH_SHORT).show()
            }

            card.setOnLongClickListener {
                AlertDialog.Builder(this)
                    .setTitle("删除收藏")
                    .setMessage("确定删除「${preset.name}」吗？")
                    .setPositiveButton("删除") { _, _ ->
                        presets.removeAt(index)
                        PresetStore.save(this, presets)
                        renderPresets()
                    }
                    .setNegativeButton("取消", null)
                    .show()
                true
            }

            container.addView(card)
        }
    }

    private fun openDeveloperSettings() {
        val devIntent = Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        try {
            startActivity(devIntent)
        } catch (_: Exception) {
            Toast.makeText(this, "请先在「设置 → 关于手机」中连续点击版本号开启开发者模式", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}

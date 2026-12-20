package org.fossify.gallery.activities

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Point
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.provider.MediaStore
import android.view.View
import android.view.ViewGroup
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.graphics.scale
import androidx.core.net.toUri
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.doOnLayout
import androidx.core.view.updateLayoutParams
import androidx.exifinterface.media.ExifInterface
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.bumptech.glide.load.DataSource
import com.bumptech.glide.load.DecodeFormat
import com.bumptech.glide.load.engine.DiskCacheStrategy
import com.bumptech.glide.load.engine.GlideException
import com.bumptech.glide.request.RequestListener
import com.bumptech.glide.request.RequestOptions
import com.bumptech.glide.request.target.Target
import com.canhub.cropper.CropImageView
import com.google.android.material.snackbar.Snackbar
import com.zomato.photofilters.FilterPack
import com.zomato.photofilters.imageprocessors.Filter
import org.fossify.commons.dialogs.ColorPickerDialog
import org.fossify.commons.extensions.applyColorFilter
import org.fossify.commons.extensions.setFillWithStroke
import org.fossify.commons.extensions.beGone
import org.fossify.commons.extensions.beGoneIf
import org.fossify.commons.extensions.beVisible
import org.fossify.commons.extensions.beVisibleIf
import org.fossify.commons.extensions.checkAppSideloading
import org.fossify.commons.extensions.getCompressionFormat
import org.fossify.commons.extensions.getFileOutputStream
import org.fossify.commons.extensions.getFilenameFromPath
import org.fossify.commons.extensions.getProperBackgroundColor
import org.fossify.commons.extensions.getProperPrimaryColor
import org.fossify.commons.extensions.getProperTextColor
import org.fossify.commons.extensions.getRealPathFromURI
import org.fossify.commons.extensions.isGone
import org.fossify.commons.extensions.isJpg
import org.fossify.commons.extensions.isPathOnOTG
import org.fossify.commons.extensions.isVisible
import org.fossify.commons.extensions.onGlobalLayout
import org.fossify.commons.extensions.onSeekBarChangeListener
import org.fossify.commons.extensions.rescanPaths
import org.fossify.commons.extensions.sharePathIntent
import org.fossify.commons.extensions.showErrorToast
import org.fossify.commons.extensions.toast
import org.fossify.commons.extensions.viewBinding
import org.fossify.commons.helpers.NavigationIcon
import org.fossify.commons.helpers.REAL_FILE_PATH
import org.fossify.commons.helpers.ensureBackgroundThread
import org.fossify.commons.models.FileDirItem
import org.fossify.gallery.BuildConfig
import org.fossify.gallery.R
import org.fossify.gallery.adapters.FiltersAdapter
import org.fossify.gallery.databinding.ActivityEditBinding
import org.fossify.gallery.dialogs.ResizeDialog
import org.fossify.gallery.dialogs.SaveAsDialog
import org.fossify.gallery.extensions.backupBeforeOverwrite
import org.fossify.gallery.extensions.config
import org.fossify.gallery.extensions.ensureWritablePath
import org.fossify.gallery.extensions.exifOrientationFor
import org.fossify.gallery.extensions.fixDateTaken
import org.fossify.gallery.extensions.getCompressionFormatFromUri
import org.fossify.gallery.extensions.openEditor
import org.fossify.gallery.extensions.proposeNewFilePath
import org.fossify.gallery.extensions.readExif
import org.fossify.gallery.extensions.resolveUriScheme
import org.fossify.gallery.extensions.showContentDescriptionOnLongClick
import org.fossify.gallery.extensions.writeBitmapToCache
import org.fossify.gallery.extensions.writeExif
import org.fossify.gallery.helpers.ASPECT_RATIO_FOUR_THREE
import org.fossify.gallery.helpers.ASPECT_RATIO_FREE
import org.fossify.gallery.helpers.ASPECT_RATIO_ONE_ONE
import org.fossify.gallery.helpers.ASPECT_RATIO_SIXTEEN_NINE
import org.fossify.gallery.helpers.ASPECT_RATIO_THREE_TWO
import org.fossify.gallery.helpers.ColorModeHelper
import org.fossify.gallery.helpers.CropDraft
import org.fossify.gallery.helpers.CropState
import org.fossify.gallery.helpers.EditUndo
import org.fossify.gallery.helpers.FilterThumbnailsManager
import org.fossify.gallery.helpers.getPermissionToRequest
import org.fossify.gallery.helpers.reshapeCropFrame
import org.fossify.gallery.helpers.toShownCropFrame
import org.fossify.gallery.models.FilterItem
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import kotlin.math.abs
import kotlin.math.max

class EditActivity : BaseCropActivity() {
    companion object {
        init {
            System.loadLibrary("NativeImageProcessor")
        }

        private const val ASPECT_X = "aspectX"
        private const val ASPECT_Y = "aspectY"
        private const val CROP = "crop"

        // Edits overwrite the user's photo, so don't lower its quality more than re-encoding must.
        private const val JPEG_SAVE_QUALITY = 100

        // constants for bottom primary action groups
        private const val PRIMARY_ACTION_NONE = 0
        private const val PRIMARY_ACTION_FILTER = 1
        private const val PRIMARY_ACTION_CROP_ROTATE = 2
        private const val PRIMARY_ACTION_DRAW = 3

        private const val DISABLED_ALPHA = 0.4f

        // Long enough to read the message and reach Undo; the default 2.75 s is not.
        private const val UNDO_SNACKBAR_DURATION_MS = 8000
    }

    private lateinit var saveUri: Uri
    private var uri: Uri? = null
    private var resizeWidth = 0
    private var resizeHeight = 0
    private var drawColor = 0
    private var currPrimaryAction = PRIMARY_ACTION_NONE
    private var currAspectRatio = ASPECT_RATIO_FREE

    // Whether a fixed ratio is applied as portrait (3:4) rather than landscape (4:3).
    private var isCropFramePortrait = false

    // The crop state right after the photo loaded, to tell whether the user changed it.
    private var loadedCropState: CropState? = null
    private var wasCropDraftChecked = false
    @Volatile
    private var wasSaved = false

    // Where the crop frame was after the last drag, to tell a move from a resize.
    private var lastReleasedCropRect: Rect? = null
    private var isCropIntent = false
    private var isAspectRatioLocked = false
    private var isEditingWithThirdParty = false
    private var isSharingBitmap = false
    private var wasDrawCanvasPositioned = false
    private var oldExif: ExifInterface? = null
    private var filterInitialBitmap: Bitmap? = null
    private var originalUri: Uri? = null
    private val binding by viewBinding(ActivityEditBinding::inflate)

    private var overwriteRequested = false

    // The original's copy in the recycle bin, made right before overwriting it.
    private var backupPath: String? = null

    override val cropImageView: CropImageView
        get() = binding.cropImageView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(binding.root)
        isCropIntent = intent.extras?.get(CROP) == "true"
        setupEdgeToEdge(
            padBottomSystem = listOf(
                if (isCropIntent) {
                    binding.bottomEditorCropRotateActions.root
                } else {
                    binding.bottomEditorPrimaryActions.root
                }
            )
        )

        if (checkAppSideloading()) {
            return
        }

        setupOptionsMenu()
        keepCropFrameClearOfScreenEdges()
        handlePermission(getPermissionToRequest()) {
            if (!it) {
                toast(org.fossify.commons.R.string.no_storage_permissions)
                finish()
            }
            initEditActivity()
        }
    }

    override fun onResume() {
        super.onResume()
        isEditingWithThirdParty = false
        binding.bottomEditorDrawActions.bottomDrawWidth.setColors(getProperTextColor(), getProperPrimaryColor(), getProperBackgroundColor())
        setupTopAppBar(binding.editorAppbar, NavigationIcon.Arrow)
    }

    override fun onPause() {
        super.onPause()
        if (isFinishing) {
            keepUnsavedCropAsDraft()
        }
    }

    override fun onStop() {
        super.onStop()
        if (isEditingWithThirdParty) {
            finish()
        }
    }

    private fun setupOptionsMenu() {
        binding.editorToolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.save -> startSaveFlow(overwrite = true)
                R.id.save_as_copy -> startSaveFlow(overwrite = false)
                R.id.edit -> editWith()
                R.id.share -> shareImage()
                else -> return@setOnMenuItemClickListener false
            }
            return@setOnMenuItemClickListener true
        }
    }

    private fun initEditActivity() {
        if (intent.data == null) {
            toast(R.string.invalid_image_path)
            finish()
            return
        }

        uri = intent.data!!
        originalUri = uri
        if (uri!!.scheme != "file" && uri!!.scheme != "content") {
            toast(R.string.unknown_file_location)
            finish()
            return
        }

        val extras = intent.extras
        if (extras?.containsKey(REAL_FILE_PATH) == true) {
            val realPath = intent.extras!!.getString(REAL_FILE_PATH)
            uri = when {
                isPathOnOTG(realPath!!) -> uri
                realPath.startsWith("file:/") -> realPath.toUri()
                else -> Uri.fromFile(File(realPath))
            }
        } else {
            (getRealPathFromURI(uri!!))?.apply {
                uri = Uri.fromFile(File(this))
            }
        }

        saveUri = when {
            extras?.containsKey(MediaStore.EXTRA_OUTPUT) == true
                    && extras.get(MediaStore.EXTRA_OUTPUT) is Uri -> extras.get(MediaStore.EXTRA_OUTPUT) as Uri
            else -> uri!!
        }

        if (isCropIntent) {
            binding.bottomEditorPrimaryActions.root.beGone()

            val params = binding.bottomEditorCropRotateActions.root.layoutParams as? ConstraintLayout.LayoutParams
            if (params != null) {
                params.bottomToBottom = binding.activityEditHolder.id
                binding.bottomEditorCropRotateActions.root.layoutParams = params
            }

            binding.editorToolbar.menu.findItem(R.id.save_as_copy).isVisible = false
        }

        loadDefaultImageView()
        setupBottomActions()

        // Every crop starts free. A ratio remembered from another photo would crop
        // this one to it, even when the user only meant to rotate.
        updateAspectRatio(ASPECT_RATIO_FREE)
        binding.cropImageView.guidelines = CropImageView.Guidelines.ON
        binding.bottomAspectRatios.root.beVisible()
    }

    override fun onDestroy() {
        super.onDestroy()
        ColorModeHelper.resetColorMode(this)
    }

    private fun loadDefaultImageView() {
        binding.defaultImageView.beVisible()
        binding.cropImageView.beGone()
        binding.editorDrawCanvas.beGone()

        val options = RequestOptions()
            .skipMemoryCache(true)
            .diskCacheStrategy(DiskCacheStrategy.NONE)

        Glide.with(this)
            .asBitmap()
            .load(uri)
            .apply(options)
            .listener(object : RequestListener<Bitmap> {
                override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Bitmap>, isFirstResource: Boolean): Boolean {
                    ColorModeHelper.resetColorMode(this@EditActivity)
                    if (uri != originalUri) {
                        uri = originalUri
                        Handler().post {
                            loadDefaultImageView()
                        }
                    }
                    return false
                }

                override fun onResourceReady(
                    bitmap: Bitmap,
                    model: Any,
                    target: Target<Bitmap>,
                    dataSource: DataSource,
                    isFirstResource: Boolean
                ): Boolean {
                    ColorModeHelper.setColorModeForImage(this@EditActivity, bitmap, config.ultraHdrRendering)
                    val currentFilter = getFiltersAdapter()?.getCurrentFilter()
                    if (filterInitialBitmap == null) {
                        loadCropImageView()
                        bottomCropRotateClicked()
                    }

                    if (filterInitialBitmap != null && currentFilter != null && currentFilter.filter.name != getString(org.fossify.commons.R.string.none)) {
                        binding.defaultImageView.onGlobalLayout {
                            applyFilter(currentFilter)
                        }
                    } else {
                        filterInitialBitmap = bitmap
                    }

                    if (isCropIntent) {
                        binding.bottomEditorPrimaryActions.bottomPrimaryFilter.beGone()
                        binding.bottomEditorPrimaryActions.bottomPrimaryDraw.beGone()
                    }

                    return false
                }
            }).into(binding.defaultImageView)
    }

    private fun loadCropImageView() {
        binding.defaultImageView.beGone()
        binding.editorDrawCanvas.beGone()
        binding.cropImageView.apply {
            beVisible()
            setImageUriAsync(uri)
            guidelines = CropImageView.Guidelines.ON

            if (isCropIntent && shouldCropSquare()) {
                updateAspectRatio(ASPECT_RATIO_ONE_ONE)
                // The calling app needs a square, so the other ratios stay in place, dimmed.
                isAspectRatioLocked = true
                updateAspectRatioButtons()
            }
        }
    }

    /**
     * The crop frame starts as the whole image, so on a full-width photo its side handles
     * would sit in the system back-gesture zone, and dragging one would close the editor.
     * Inset the crop view past that zone, plus a little room so a handle is easy to grab.
     */
    private fun keepCropFrameClearOfScreenEdges() {
        val clearance = resources.getDimensionPixelSize(R.dimen.crop_edge_clearance)
        // Read the window's own insets: an ancestor may consume them before they reach us.
        binding.activityEditHolder.doOnLayout { holder ->
            val insets = ViewCompat.getRootWindowInsets(holder) ?: return@doOnLayout
            val gestures = insets.getInsets(WindowInsetsCompat.Type.systemGestures())
            binding.cropImageView.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = gestures.left + clearance
                rightMargin = gestures.right + clearance
            }
        }
    }

    private fun onCropImageLoaded() {
        matchCropFrameOrientationToPhoto()
        updateAspectRatio(currAspectRatio)
        lastReleasedCropRect = binding.cropImageView.cropRect
        loadedCropState = captureCropState()
        updateCropMoveHint()
        restoreCropDraft()
    }

    private fun cropDraftKey() = uri?.toString()

    /** Leaving without saving keeps the crop, so an accidental Back loses nothing. */
    private fun keepUnsavedCropAsDraft() {
        val key = cropDraftKey() ?: return
        val current = captureCropState()
        if (wasSaved || current == null || !binding.cropImageView.isVisible() || !isChangedFromLoaded(current)) {
            CropDraft.clear(key)
            return
        }
        CropDraft.save(key, current)
    }

    private fun isChangedFromLoaded(state: CropState): Boolean {
        val loaded = loadedCropState ?: return false
        return state.cropRect != loaded.cropRect ||
            state.rotatedDegrees != loaded.rotatedDegrees ||
            state.isFlippedHorizontally != loaded.isFlippedHorizontally ||
            state.isFlippedVertically != loaded.isFlippedVertically
    }

    private fun restoreCropDraft() {
        if (wasCropDraftChecked) return
        wasCropDraftChecked = true
        val draft = CropDraft.take(cropDraftKey() ?: return) ?: return

        restoreCropState(draft)
        Snackbar.make(binding.root, R.string.crop_draft_restored, UNDO_SNACKBAR_DURATION_MS)
            .setAnchorView(binding.bottomAspectRatios.root)
            .setAction(org.fossify.commons.R.string.discard) { resetCrop() }
            .show()
    }

    /** A drag that kept the frame's size but changed its place was a move. */
    private fun noteIfCropFrameWasMoved(rect: Rect?) {
        val previous = lastReleasedCropRect
        lastReleasedCropRect = rect
        if (rect == null || previous == null || config.wasCropFrameMoved) return

        // The cropper rounds to whole pixels, so allow a pixel of drift in size.
        val sameSize = abs(rect.width() - previous.width()) <= 1 &&
            abs(rect.height() - previous.height()) <= 1
        if (sameSize && (rect.left != previous.left || rect.top != previous.top)) {
            config.wasCropFrameMoved = true
            updateCropMoveHint()
        }
    }

    private fun updateCropMoveHint() {
        binding.cropMoveHint.beVisibleIf(
            !config.wasCropFrameMoved &&
                currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE &&
                binding.cropImageView.isVisible()
        )
    }

    private fun loadDrawCanvas() {
        binding.defaultImageView.beGone()
        binding.cropImageView.beGone()
        binding.editorDrawCanvas.beVisible()

        if (!wasDrawCanvasPositioned) {
            wasDrawCanvasPositioned = true
            binding.editorDrawCanvas.onGlobalLayout {
                ensureBackgroundThread {
                    fillCanvasBackground()
                }
            }
        }
    }

    private fun fillCanvasBackground() {
        val size = Point()
        windowManager.defaultDisplay.getSize(size)
        val options = RequestOptions()
            .format(DecodeFormat.PREFER_ARGB_8888)
            .skipMemoryCache(true)
            .diskCacheStrategy(DiskCacheStrategy.NONE)
            .fitCenter()

        try {
            val builder = Glide.with(applicationContext)
                .asBitmap()
                .load(uri)
                .apply(options)
                .into(binding.editorDrawCanvas.width, binding.editorDrawCanvas.height)

            val bitmap = builder.get()
            runOnUiThread {
                binding.editorDrawCanvas.apply {
                    updateBackgroundBitmap(bitmap)
                    layoutParams.width = bitmap.width
                    layoutParams.height = bitmap.height
                    y = (height - bitmap.height) / 2f
                    requestLayout()
                }
            }
        } catch (e: Exception) {
            showErrorToast(e)
        }
    }

    private fun setOldExif() {
        oldExif = readExif(uri!!)
    }

    private fun startSaveFlow(overwrite: Boolean) {
        overwriteRequested = overwrite
        setOldExif()
        when {
            binding.cropImageView.isVisible() -> {
                if (!overwrite || !trySaveOrientationOnly()) {
                    cropImage()
                }
            }

            binding.editorDrawCanvas.isVisible() -> saveDrawnImage()
            else -> saveFilteredImage(overwrite)
        }
    }

    /**
     * When the only edits are rotations and flips of a JPEG, store them in the EXIF orientation
     * tag instead of re-encoding the pixels, so the photo loses no quality.
     * Returns false if the edit needs re-encoding; falls back to it itself if writing fails.
     */
    private fun trySaveOrientationOnly(): Boolean {
        if (isCropIntent || resizeWidth > 0 || resizeHeight > 0) return false
        val path = saveUri?.takeIf { it.scheme == "file" }?.path ?: return false
        if (!path.isJpg()) return false

        val cropView = binding.cropImageView
        val cropRect = cropView.cropRect ?: return false
        val wholeRect = cropView.wholeImageRect ?: return false
        if (cropRect != wholeRect) return false

        val orientation = exifOrientationFor(
            degrees = cropView.rotatedDegrees,
            flipHorizontally = cropView.isFlippedHorizontally,
            flipVertically = cropView.isFlippedVertically
        )

        ensureWritablePath(targetPath = path, confirmOverwrite = false) {
            ensureBackgroundThread {
                try {
                    backupPath = backupBeforeOverwrite(path)
                    ExifInterface(path).apply {
                        setAttribute(ExifInterface.TAG_ORIENTATION, orientation.toString())
                        saveAttributes()
                    }
                    setResult(RESULT_OK, intent)
                    scanFinalPath(path)
                } catch (_: Exception) {
                    runOnUiThread { cropImage() }
                }
            }
        }
        return true
    }

    private fun saveDrawnImage() {
        saveBitmap(
            overwrite = overwriteRequested,
            bitmap = binding.editorDrawCanvas.getBitmap()
        )
    }

    override fun onImageCropped(bitmap: Bitmap?, error: Exception?) {
        if (isFinishing || isDestroyed) return
        if (error != null || bitmap == null) {
            toast("${getString(R.string.image_editing_failed)}: ${error?.message}")
            return
        }

        setOldExif()

        if (isSharingBitmap) {
            isSharingBitmap = false
            shareBitmap(bitmap)
            return
        }

        if (isCropIntent) {
            resolveUriScheme(
                uri = saveUri,
                onPath = { saveBitmapToPath(bitmap, it, true) },
                onContentUri = {
                    saveBitmapToContentUri(bitmap, it, showSavingToast = true, isCropCommit = true)
                }
            )
            return
        }

        saveBitmap(overwriteRequested, bitmap, showSavingToast = true)
    }

    private fun getOriginalBitmap(): Bitmap {
        return Glide.with(applicationContext)
            .asBitmap()
            .load(uri)
            .submit(Target.SIZE_ORIGINAL, Target.SIZE_ORIGINAL)
            .get()
    }

    private fun withFilteredImage(callback: (Bitmap) -> Unit) {
        val currentFilter = getFiltersAdapter()?.getCurrentFilter()?.filter ?: return
        freeMemory()
        ensureBackgroundThread {
            try {
                val original = getOriginalBitmap()
                currentFilter.processFilter(original)
                callback(original)
            } catch (_: OutOfMemoryError) {
                toast(org.fossify.commons.R.string.out_of_memory_error)
            }
        }
    }

    private fun saveFilteredImage(overwrite: Boolean) {
        if (overwrite) {
            withFilteredImage {
                saveBitmap(true, it)
            }
        } else {
            resolveSaveAsPath { path ->
                withFilteredImage {
                    saveBitmapToPath(it, path, showSavingToast = true)
                }
            }
        }
    }

    private fun shareImage() {
        ensureBackgroundThread {
            when {
                binding.defaultImageView.isVisible() -> {
                    val currentFilter = getFiltersAdapter()?.getCurrentFilter()
                    if (currentFilter == null) {
                        toast(org.fossify.commons.R.string.unknown_error_occurred)
                        return@ensureBackgroundThread
                    }

                    val originalBitmap = getOriginalBitmap()
                    currentFilter.filter.processFilter(originalBitmap)
                    shareBitmap(originalBitmap)
                }

                binding.cropImageView.isVisible() -> {
                    isSharingBitmap = true
                    runOnUiThread {
                        cropImage()
                    }
                }

                binding.editorDrawCanvas.isVisible() -> shareBitmap(binding.editorDrawCanvas.getBitmap())
            }
        }
    }

    private fun shareBitmap(bitmap: Bitmap) {
        writeBitmapToCache(saveUri, bitmap) {
            if (it != null) {
                sharePathIntent(it, BuildConfig.APPLICATION_ID)
            } else {
                toast(org.fossify.commons.R.string.unknown_error_occurred)
            }
        }
    }

    private fun getFiltersAdapter(): FiltersAdapter? {
        return binding.bottomEditorFilterActions.bottomActionsFilterList.adapter as? FiltersAdapter
    }

    private fun setupBottomActions() {
        setupPrimaryActionButtons()
        setupCropRotateActionButtons()
        setupAspectRatioButtons()
        setupDrawButtons()
    }

    private fun setupPrimaryActionButtons() {
        binding.bottomEditorPrimaryActions.bottomPrimaryFilter.setOnClickListener {
            bottomFilterClicked()
        }

        binding.bottomEditorPrimaryActions.bottomPrimaryCropRotate.setOnClickListener {
            bottomCropRotateClicked()
        }

        binding.bottomEditorPrimaryActions.bottomPrimaryDraw.setOnClickListener {
            bottomDrawClicked()
        }
        arrayOf(
            binding.bottomEditorPrimaryActions.bottomPrimaryFilter,
            binding.bottomEditorPrimaryActions.bottomPrimaryCropRotate,
            binding.bottomEditorPrimaryActions.bottomPrimaryDraw
        ).forEach {
            it.showContentDescriptionOnLongClick()
        }
    }

    private fun bottomFilterClicked() {
        currPrimaryAction = if (currPrimaryAction == PRIMARY_ACTION_FILTER) {
            PRIMARY_ACTION_NONE
        } else {
            PRIMARY_ACTION_FILTER
        }
        updatePrimaryActionButtons()
    }

    private fun bottomCropRotateClicked() {
        currPrimaryAction = if (currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE) {
            PRIMARY_ACTION_NONE
        } else {
            PRIMARY_ACTION_CROP_ROTATE
        }
        updatePrimaryActionButtons()
    }

    private fun bottomDrawClicked() {
        currPrimaryAction = if (currPrimaryAction == PRIMARY_ACTION_DRAW) {
            PRIMARY_ACTION_NONE
        } else {
            PRIMARY_ACTION_DRAW
        }
        updatePrimaryActionButtons()
    }

    private fun setupCropRotateActionButtons() {
        binding.cropImageView.setOnSetImageUriCompleteListener { _, _, error ->
            if (error == null) {
                onCropImageLoaded()
            }
        }

        binding.cropImageView.setOnSetCropOverlayReleasedListener { rect ->
            noteIfCropFrameWasMoved(rect)
        }

        binding.bottomEditorCropRotateActions.bottomRotate.setOnClickListener {
            binding.cropImageView.rotateImage(90)
        }

        binding.bottomEditorCropRotateActions.bottomResize.beGoneIf(isCropIntent)
        binding.bottomEditorCropRotateActions.bottomResize.setOnClickListener {
            resizeImage()
        }

        binding.bottomEditorCropRotateActions.bottomFlipHorizontally.setOnClickListener {
            binding.cropImageView.flipImageHorizontally()
        }

        binding.bottomEditorCropRotateActions.bottomFlipVertically.setOnClickListener {
            binding.cropImageView.flipImageVertically()
        }

        binding.bottomEditorCropRotateActions.bottomReset.setOnClickListener {
            resetCrop()
        }

        arrayOf(
            binding.bottomEditorCropRotateActions.bottomRotate,
            binding.bottomEditorCropRotateActions.bottomResize,
            binding.bottomEditorCropRotateActions.bottomFlipHorizontally,
            binding.bottomEditorCropRotateActions.bottomFlipVertically,
            binding.bottomEditorCropRotateActions.bottomReset
        ).forEach {
            it.showContentDescriptionOnLongClick()
        }
    }

    private fun setupAspectRatioButtons() {
        binding.bottomAspectRatios.bottomAspectRatioFree.setOnClickListener {
            updateAspectRatio(ASPECT_RATIO_FREE)
        }

        binding.bottomAspectRatios.bottomAspectRatioOneOne.setOnClickListener {
            updateAspectRatio(ASPECT_RATIO_ONE_ONE)
        }

        binding.bottomAspectRatios.bottomAspectRatioFourThree.setOnClickListener {
            updateAspectRatio(ASPECT_RATIO_FOUR_THREE)
        }

        binding.bottomAspectRatios.bottomAspectRatioThreeTwo.setOnClickListener {
            updateAspectRatio(ASPECT_RATIO_THREE_TWO)
        }

        binding.bottomAspectRatios.bottomAspectRatioSixteenNine.setOnClickListener {
            updateAspectRatio(ASPECT_RATIO_SIXTEEN_NINE)
        }

        binding.bottomAspectRatios.bottomAspectRatioSwap.setOnClickListener {
            isCropFramePortrait = !isCropFramePortrait
            updateAspectRatio(currAspectRatio)
        }
        binding.bottomAspectRatios.bottomAspectRatioSwap.showContentDescriptionOnLongClick()

        updateAspectRatioButtons()
    }

    private fun setupDrawButtons() {
        updateDrawColor(config.lastEditorDrawColor)
        binding.bottomEditorDrawActions.bottomDrawWidth.progress = config.lastEditorBrushSize
        updateBrushSize(config.lastEditorBrushSize)

        binding.bottomEditorDrawActions.bottomDrawColorClickable.setOnClickListener {
            ColorPickerDialog(this, drawColor) { wasPositivePressed, color ->
                if (wasPositivePressed) {
                    updateDrawColor(color)
                }
            }
        }

        binding.bottomEditorDrawActions.bottomDrawWidth.onSeekBarChangeListener {
            config.lastEditorBrushSize = it
            updateBrushSize(it)
        }

        binding.bottomEditorDrawActions.bottomDrawUndo.setOnClickListener {
            binding.editorDrawCanvas.undo()
        }
    }

    private fun updateBrushSize(percent: Int) {
        binding.editorDrawCanvas.updateBrushSize(percent)
        val scale = max(0.03f, percent / 100f)
        binding.bottomEditorDrawActions.bottomDrawColor.scaleX = scale
        binding.bottomEditorDrawActions.bottomDrawColor.scaleY = scale
    }

    private fun updatePrimaryActionButtons() {
        if (binding.cropImageView.isGone() && currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE) {
            loadCropImageView()
        } else if (binding.defaultImageView.isGone() && currPrimaryAction == PRIMARY_ACTION_FILTER) {
            loadDefaultImageView()
        } else if (binding.editorDrawCanvas.isGone() && currPrimaryAction == PRIMARY_ACTION_DRAW) {
            loadDrawCanvas()
        }

        arrayOf(
            binding.bottomEditorPrimaryActions.bottomPrimaryFilter,
            binding.bottomEditorPrimaryActions.bottomPrimaryCropRotate,
            binding.bottomEditorPrimaryActions.bottomPrimaryDraw
        ).forEach {
            it.applyColorFilter(Color.WHITE)
        }

        val currentPrimaryActionButton = when (currPrimaryAction) {
            PRIMARY_ACTION_FILTER -> binding.bottomEditorPrimaryActions.bottomPrimaryFilter
            PRIMARY_ACTION_CROP_ROTATE -> binding.bottomEditorPrimaryActions.bottomPrimaryCropRotate
            PRIMARY_ACTION_DRAW -> binding.bottomEditorPrimaryActions.bottomPrimaryDraw
            else -> null
        }

        currentPrimaryActionButton?.applyColorFilter(getProperPrimaryColor())
        binding.bottomEditorFilterActions.root.beVisibleIf(currPrimaryAction == PRIMARY_ACTION_FILTER)
        binding.bottomEditorCropRotateActions.root.beVisibleIf(currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE)
        binding.bottomEditorDrawActions.root.beVisibleIf(currPrimaryAction == PRIMARY_ACTION_DRAW)

        if (currPrimaryAction == PRIMARY_ACTION_FILTER && binding.bottomEditorFilterActions.bottomActionsFilterList.adapter == null) {
            ensureBackgroundThread {
                val thumbnailSize = resources.getDimension(R.dimen.bottom_filters_thumbnail_size).toInt()

                val bitmap = try {
                    Glide.with(this)
                        .asBitmap()
                        .load(uri).listener(object : RequestListener<Bitmap> {
                            override fun onLoadFailed(e: GlideException?, model: Any?, target: Target<Bitmap>, isFirstResource: Boolean): Boolean {
                                showErrorToast(e.toString())
                                return false
                            }

                            override fun onResourceReady(
                                resource: Bitmap,
                                model: Any,
                                target: Target<Bitmap>,
                                dataSource: DataSource,
                                isFirstResource: Boolean
                            ) = false
                        })
                        .submit(thumbnailSize, thumbnailSize)
                        .get()
                } catch (e: GlideException) {
                    showErrorToast(e)
                    finish()
                    return@ensureBackgroundThread
                }

                runOnUiThread {
                    val filterThumbnailsManager = FilterThumbnailsManager()
                    filterThumbnailsManager.clearThumbs()

                    val noFilter = Filter(getString(org.fossify.commons.R.string.none))
                    filterThumbnailsManager.addThumb(FilterItem(bitmap, noFilter))

                    FilterPack.getFilterPack(this).forEach {
                        val filterItem = FilterItem(bitmap, it)
                        filterThumbnailsManager.addThumb(filterItem)
                    }

                    val filterItems = filterThumbnailsManager.processThumbs()
                    val adapter = FiltersAdapter(applicationContext, filterItems) {
                        val layoutManager = binding.bottomEditorFilterActions.bottomActionsFilterList.layoutManager as LinearLayoutManager
                        applyFilter(filterItems[it])

                        if (it == layoutManager.findLastCompletelyVisibleItemPosition() || it == layoutManager.findLastVisibleItemPosition()) {
                            binding.bottomEditorFilterActions.bottomActionsFilterList.smoothScrollBy(thumbnailSize, 0)
                        } else if (it == layoutManager.findFirstCompletelyVisibleItemPosition() || it == layoutManager.findFirstVisibleItemPosition()) {
                            binding.bottomEditorFilterActions.bottomActionsFilterList.smoothScrollBy(-thumbnailSize, 0)
                        }
                    }

                    binding.bottomEditorFilterActions.bottomActionsFilterList.adapter = adapter
                    adapter.notifyDataSetChanged()
                }
            }
        }

        binding.bottomAspectRatios.root.beVisibleIf(currPrimaryAction == PRIMARY_ACTION_CROP_ROTATE)
        updateCropMoveHint()
    }

    private fun applyFilter(filterItem: FilterItem) {
        val newBitmap = Bitmap.createBitmap(filterInitialBitmap!!)
        binding.defaultImageView.setImageBitmap(filterItem.filter.processFilter(newBitmap))
    }

    private fun updateAspectRatio(aspectRatio: Int) {
        currAspectRatio = aspectRatio
        updateAspectRatioButtons()

        binding.cropImageView.apply {
            val (long, short) = when (aspectRatio) {
                ASPECT_RATIO_ONE_ONE -> 1 to 1
                ASPECT_RATIO_FOUR_THREE -> 4 to 3
                ASPECT_RATIO_THREE_TWO -> 3 to 2
                ASPECT_RATIO_SIXTEEN_NINE -> 16 to 9
                else -> {
                    // Unlocking also rebuilds the frame, from the last frame placed but with
                    // the current zoom, which squeezes it into a sliver once zoomed. Keep the
                    // user's frame as it is instead.
                    val before = cropRect
                    withoutAutoZoom {
                        setFixedAspectRatio(false)
                        if (before != null) {
                            placeCropFrame(before, rotatedDegrees, isFlippedHorizontally, isFlippedVertically)
                        }
                    }
                    return
                }
            }

            val (shownWidth, shownHeight) = if (isCropFramePortrait) short to long else long to short
            // Changing the ratio rebuilds the frame centred on the whole photo, which can be
            // anywhere on screen once zoomed. Remember the user's frame to reshape it instead.
            val before = cropRect
            withoutAutoZoom {
                setAspectRatio(shownWidth, shownHeight)

                val image = wholeImageRect
                if (before != null && image != null) {
                    // The frame is kept in the photo's own pixels, before rotation.
                    val isTurned = rotatedDegrees % 180 != 0
                    val reshaped = if (isTurned) {
                        reshapeCropFrame(before, image, shownHeight, shownWidth)
                    } else {
                        reshapeCropFrame(before, image, shownWidth, shownHeight)
                    }
                    placeCropFrame(reshaped, rotatedDegrees, isFlippedHorizontally, isFlippedVertically)
                }
            }
        }
    }

    /**
     * Each frame change starts an animated auto-zoom, and several in a row fight each
     * other and leave the frame misplaced. Turning auto-zoom off zooms out at once;
     * turning it back on zooms once, to fit the final frame.
     */
    private fun withoutAutoZoom(block: () -> Unit) {
        val cropView = binding.cropImageView
        val wasEnabled = cropView.isAutoZoomEnabled
        cropView.isAutoZoomEnabled = false
        try {
            block()
        } finally {
            cropView.isAutoZoomEnabled = wasEnabled
        }
    }

    /**
     * Sets the crop frame, rotation and flips. The cropper maps a frame onto the screen
     * with its current zoom and then zooms again, which misplaces it when zoomed in,
     * so start from the unzoomed photo.
     */
    private fun placeCropFrame(rect: Rect, degrees: Int, flipHorizontally: Boolean, flipVertically: Boolean) {
        binding.cropImageView.apply {
            // Also puts back the photo's own rotation and no flips, so reapply the user's.
            resetCropRect()
            rotatedDegrees = degrees
            isFlippedHorizontally = flipHorizontally
            isFlippedVertically = flipVertically
            // The getter gives the photo's own pixels, the setter wants the photo as shown.
            val image = wholeImageRect ?: return
            cropRect = toShownCropFrame(rect, image, degrees, flipHorizontally, flipVertically)
        }
    }

    /** Fixed ratios start in the photo's own orientation, as it is shown. */
    private fun matchCropFrameOrientationToPhoto() {
        val image = binding.cropImageView.wholeImageRect ?: return
        val isTurned = binding.cropImageView.rotatedDegrees % 180 != 0
        val shownWidth = if (isTurned) image.height() else image.width()
        val shownHeight = if (isTurned) image.width() else image.height()
        isCropFramePortrait = shownHeight > shownWidth
    }

    private fun updateAspectRatioButtons() {
        val ratios = binding.bottomAspectRatios
        arrayOf(
            ratios.bottomAspectRatioFree,
            ratios.bottomAspectRatioOneOne,
            ratios.bottomAspectRatioFourThree,
            ratios.bottomAspectRatioThreeTwo,
            ratios.bottomAspectRatioSixteenNine,
        ).forEach {
            it.setTextColor(Color.WHITE)
            it.setEnabledDimmed(!isAspectRatioLocked)
        }

        val currentAspectRatioButton = when (currAspectRatio) {
            ASPECT_RATIO_ONE_ONE -> ratios.bottomAspectRatioOneOne
            ASPECT_RATIO_FOUR_THREE -> ratios.bottomAspectRatioFourThree
            ASPECT_RATIO_THREE_TWO -> ratios.bottomAspectRatioThreeTwo
            ASPECT_RATIO_SIXTEEN_NINE -> ratios.bottomAspectRatioSixteenNine
            else -> ratios.bottomAspectRatioFree
        }

        currentAspectRatioButton.setTextColor(getProperPrimaryColor())

        // Free and 1:1 have no orientation to swap.
        val canSwap = !isAspectRatioLocked &&
            currAspectRatio != ASPECT_RATIO_FREE && currAspectRatio != ASPECT_RATIO_ONE_ONE
        ratios.bottomAspectRatioSwap.setEnabledDimmed(canSwap)
    }

    private fun View.setEnabledDimmed(enabled: Boolean) {
        isEnabled = enabled
        alpha = if (enabled) 1f else DISABLED_ALPHA
    }

    private fun captureCropState(): CropState? {
        val cropView = binding.cropImageView
        return CropState(
            cropRect = cropView.cropRect ?: return null,
            rotatedDegrees = cropView.rotatedDegrees,
            isFlippedHorizontally = cropView.isFlippedHorizontally,
            isFlippedVertically = cropView.isFlippedVertically,
            aspectRatio = currAspectRatio,
            isFramePortrait = isCropFramePortrait,
        )
    }

    private fun restoreCropState(state: CropState) {
        isCropFramePortrait = state.isFramePortrait
        withoutAutoZoom {
            updateAspectRatio(state.aspectRatio)
            placeCropFrame(state.cropRect, state.rotatedDegrees, state.isFlippedHorizontally, state.isFlippedVertically)
        }
    }

    /** Puts back the whole photo as loaded, with an Undo in case the tap was a slip. */
    private fun resetCrop() {
        val before = captureCropState() ?: return
        if (!isAspectRatioLocked) {
            updateAspectRatio(ASPECT_RATIO_FREE)
        }
        // Clearing the frame below would otherwise start an auto-zoom that lands after the reset.
        withoutAutoZoom {
            binding.cropImageView.apply {
                // Setting cropRect also makes it the frame resetCropRect goes back to. Clear it
                // first, or Reset only puts back the last frame placed by a ratio change or an Undo.
                cropRect = null
                resetCropRect()
            }
        }
        matchCropFrameOrientationToPhoto()

        Snackbar.make(binding.root, R.string.crop_was_reset, UNDO_SNACKBAR_DURATION_MS)
            .setAnchorView(binding.bottomAspectRatios.root)
            .setAction(org.fossify.commons.R.string.undo) { restoreCropState(before) }
            .show()
    }

    private fun updateDrawColor(color: Int) {
        drawColor = color
        binding.bottomEditorDrawActions.bottomDrawColor
            .setFillWithStroke(color, getProperBackgroundColor())
        config.lastEditorDrawColor = color
        binding.editorDrawCanvas.updateColor(color)
    }

    private fun resizeImage() {
        val point = getAreaSize()
        if (point == null) {
            toast(org.fossify.commons.R.string.unknown_error_occurred)
            return
        }

        ResizeDialog(this, point) {
            resizeWidth = it.x
            resizeHeight = it.y
            cropImage()
        }
    }

    private fun shouldCropSquare(): Boolean {
        val extras = intent.extras
        return if (extras != null && extras.containsKey(ASPECT_X) && extras.containsKey(ASPECT_Y)) {
            extras.getInt(ASPECT_X) == extras.getInt(ASPECT_Y)
        } else {
            false
        }
    }

    private fun getAreaSize(): Point? {
        val rect = binding.cropImageView.cropRect ?: return null
        val rotation = binding.cropImageView.rotatedDegrees
        return if (rotation == 0 || rotation == 180) {
            Point(rect.width(), rect.height())
        } else {
            Point(rect.height(), rect.width())
        }
    }

    private fun resolveSaveAsPath(callback: (String) -> Unit) {
        runOnUiThread {
            resolveUriScheme(
                uri = saveUri,
                onPath = {
                    SaveAsDialog(this, it, true, callback = callback)
                },
                onContentUri = {
                    val (path, append) = proposeNewFilePath(it)
                    SaveAsDialog(this, path, append, callback = callback)
                }
            )
        }
    }

    private fun saveBitmap(overwrite: Boolean, bitmap: Bitmap, showSavingToast: Boolean = true) {
        if (overwrite) {
            resolveUriScheme(
                uri = saveUri,
                onPath = { path ->
                    ensureWritablePath(targetPath = path, confirmOverwrite = false) {
                        saveBitmapToPath(bitmap, it, showSavingToast, backupFirst = true)
                    }
                },
                onContentUri = { contentUri ->
                    saveBitmapToContentUri(bitmap, contentUri, showSavingToast, isCropCommit = false)
                }
            )
        } else {
            resolveSaveAsPath { path ->
                saveBitmapToPath(bitmap, path, showSavingToast)
            }
        }
    }

    private fun finishCropResultForContent(uri: Uri) {
        val result = Intent().apply {
            data = uri
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        setResult(RESULT_OK, result)
        finish()
    }

    private fun freeMemory() {
        // clean up everything to free as much memory as possible
        binding.defaultImageView.setImageResource(0)
        binding.cropImageView.setImageBitmap(null)
        binding.bottomEditorFilterActions.bottomActionsFilterList.adapter = null
        binding.bottomEditorFilterActions.bottomActionsFilterList.beGone()
    }

    private fun saveBitmapToPath(bitmap: Bitmap, path: String, showSavingToast: Boolean, backupFirst: Boolean = false) {
        try {
            ensureBackgroundThread {
                if (backupFirst) {
                    backupPath = backupBeforeOverwrite(path)
                }

                val file = File(path)
                val fileDirItem = FileDirItem(path, path.getFilenameFromPath())
                try {
                    val out = FileOutputStream(file)
                    saveBitmapToFile(file, bitmap, out, showSavingToast)
                } catch (e: Exception) {
                    getFileOutputStream(fileDirItem, true) {
                        if (it != null) {
                            saveBitmapToFile(file, bitmap, it, showSavingToast)
                        } else {
                            toast(R.string.image_editing_failed)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            showErrorToast(e)
        } catch (e: OutOfMemoryError) {
            toast(org.fossify.commons.R.string.out_of_memory_error)
        }
    }

    private fun saveBitmapToFile(file: File, bitmap: Bitmap, out: OutputStream, showSavingToast: Boolean) {
        if (showSavingToast) {
            toast(org.fossify.commons.R.string.saving)
        }

        out.use {
            if (resizeWidth > 0 && resizeHeight > 0) {
                val resized = bitmap.scale(resizeWidth, resizeHeight, false)
                resized.compress(file.absolutePath.getCompressionFormat(), JPEG_SAVE_QUALITY, out)
            } else {
                bitmap.compress(file.absolutePath.getCompressionFormat(), JPEG_SAVE_QUALITY, out)
            }
        }

        writeExif(oldExif, file.toUri())
        setResult(RESULT_OK, intent)
        scanFinalPath(file.absolutePath)
    }

    private fun saveBitmapToContentUri(
        bitmap: Bitmap,
        uri: Uri,
        showSavingToast: Boolean,
        isCropCommit: Boolean
    ) {
        if (showSavingToast) {
            toast(org.fossify.commons.R.string.saving)
        }

        ensureBackgroundThread {
            var out: OutputStream? = null
            try {
                out = contentResolver.openOutputStream(uri, "wt")
                    ?: contentResolver.openOutputStream(uri)
                if (out == null) {
                    val (path, append) = proposeNewFilePath(uri)
                    runOnUiThread {
                        SaveAsDialog(this, path, append) { path ->
                            saveBitmapToPath(bitmap, path, showSavingToast)
                        }
                    }
                    return@ensureBackgroundThread
                }

                bitmap.compress(getCompressionFormatFromUri(uri), JPEG_SAVE_QUALITY, out)
                out.flush()
                writeExif(oldExif, uri)

                runOnUiThread {
                    wasSaved = true
                    if (isCropCommit) {
                        finishCropResultForContent(uri)
                    } else {
                        setResult(RESULT_OK, intent)
                        toast(org.fossify.commons.R.string.file_saved)
                        finish()
                    }
                }
            } catch (e: Exception) {
                showErrorToast(e)
            } finally {
                try { out?.close() } catch (_: Exception) {}
            }
        }
    }

    private fun editWith() {
        openEditor(uri.toString(), true)
        isEditingWithThirdParty = true
    }

    private fun scanFinalPath(path: String) {
        wasSaved = true
        val paths = arrayListOf(path)
        rescanPaths(paths) {
            fixDateTaken(paths, false)
            setResult(RESULT_OK, intent)

            // Our own viewer confirms the save with an Undo snackbar instead.
            val backup = backupPath
            if (backup != null) {
                EditUndo.record(path, backup)
            }
            if (backup == null || referrer?.host != packageName) {
                toast(org.fossify.commons.R.string.file_saved)
            }
            finish()
        }
    }
}

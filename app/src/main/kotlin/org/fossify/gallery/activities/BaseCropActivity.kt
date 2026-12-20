package org.fossify.gallery.activities

import android.graphics.Bitmap
import android.view.View
import androidx.core.view.isInvisible
import androidx.lifecycle.lifecycleScope
import com.canhub.cropper.CropImageView
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

abstract class BaseCropActivity : SimpleActivity() {
    private var bitmapCroppingJob: Job? = null

    abstract val cropImageView: CropImageView

    abstract fun onImageCropped(bitmap: Bitmap?, error: Exception?)

    private fun setCropProgressBarVisibility(visible: Boolean) {
        cropImageView
            .findViewById<View>(com.canhub.cropper.R.id.CropProgressBar)
            ?.isInvisible = visible.not()
    }

    protected fun cropImage() {
        setCropProgressBarVisibility(true)
        bitmapCroppingJob?.cancel()
        bitmapCroppingJob = lifecycleScope.launch(CoroutineExceptionHandler { _, t ->
            onImageCropped(bitmap = null, error = Exception(t))
        }) {
            val bitmap = try {
                withContext(Dispatchers.Default) {
                    cropImageView.getCroppedImage()
                }
            } finally {
                // Keep the spinner up for the whole crop, so the user doesn't tap ✓ again.
                // A cancelled crop leaves it to the crop that replaced it.
                if (bitmapCroppingJob == coroutineContext.job) {
                    setCropProgressBarVisibility(false)
                }
            }
            onImageCropped(bitmap, null)
        }
    }
}

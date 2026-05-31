package com.study.clock.ml

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.core.content.FileProvider
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarkerResult
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object GazeDataLogger {
    private var appContext: Context? = null
    private var currentSessionDir: File? = null
    private var currentFile: File? = null
    private var fileOutputStream: FileOutputStream? = null
    private var isSessionActive = false
    private var videoFramesDir: File? = null
    private var frameCounter = 0
    private var sessionTimeStamp = ""
    private val ioExecutor = java.util.concurrent.Executors.newSingleThreadExecutor()

    /** 저장된 ZIP 로그 파일들이 보관되는 앱 전용 디렉토리 반환 */
    fun getLogsDir(context: Context): File {
        return File(context.getExternalFilesDir(null), "gaze_logs").apply {
            if (!exists()) mkdirs()
        }
    }

    /** 저장된 ZIP 파일 목록 반환 */
    fun getSavedFiles(context: Context): List<File> {
        val dir = getLogsDir(context)
        val dateDirs = dir.listFiles { f -> f.isDirectory } ?: emptyArray()
        return dateDirs.flatMap { it.listFiles()?.toList() ?: emptyList() }.sortedByDescending { it.lastModified() }
    }

    /** 특정 ZIP 파일을 안드로이드 공유 인텐트로 내보내기 */
    fun shareFile(context: Context, file: File) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "집중도 로그 내보내기").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
        } catch (e: Exception) {
            android.util.Log.e("GazeDataLogger", "파일 공유 실패", e)
            Toast.makeText(context, "⚠️ 파일 공유 중 오류: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
    }

    /** 저장된 모든 ZIP 파일을 한번에 공유 */
    fun shareAllFiles(context: Context) {
        val baseDir = getLogsDir(context)
        val dateDirs = baseDir.listFiles { f -> f.isDirectory } ?: emptyArray()
        
        if (dateDirs.isEmpty()) {
            Toast.makeText(context, "저장된 로그 파일이 없습니다.", Toast.LENGTH_SHORT).show()
            return
        }
        
        ioExecutor.execute {
            try {
                val zipsToShare = mutableListOf<File>()
                for (dateDir in dateDirs) {
                    val zipFile = File(context.cacheDir, "gaze_logs_.zip")
                    if (zipFile.exists()) zipFile.delete()
                    zipFolder(dateDir, zipFile)
                    zipsToShare.add(zipFile)
                }
                
                android.os.Handler(Looper.getMainLooper()).post {
                    try {
                        if (zipsToShare.size == 1) {
                            shareFile(context, zipsToShare.first())
                        } else {
                            val uris = ArrayList(zipsToShare.map {
                                FileProvider.getUriForFile(context, ".fileprovider", it)
                            })
                            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = "application/zip"
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(Intent.createChooser(intent, "집중도 로그 내보내기").apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            })
                        }
                    } catch (e: Exception) {
                        Toast.makeText(context, "공유 실패: ", Toast.LENGTH_LONG).show()
                    }
                }
            } catch (e: Exception) {
                android.util.Log.e("GazeDataLogger", "압축 실패", e)
            }
        }
    }

    fun startSession(context: Context): String? {
        if (isSessionActive) return null
        
        try {
            appContext = context.applicationContext
            sessionTimeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            
            // 1단계: 초고속 비동기 저장을 위해 외부 접근 차단 및 성능이 제일 빠른 내부 캐시 저장소(cacheDir)에 임시 생성
            val logsDir = File(context.cacheDir, "gaze_temp_logs").apply {
                if (!exists()) mkdirs()
            }
            
            // 세션만의 유니크한 임시 디렉토리 생성
            currentSessionDir = File(logsDir, "session_$sessionTimeStamp").apply {
                if (!exists()) mkdirs()
            }
            
            val fileName = "gaze_log_$sessionTimeStamp.json"
            currentFile = File(currentSessionDir, fileName)
            fileOutputStream = FileOutputStream(currentFile, true)
            
            // 영상 프레임 시퀀스를 저장할 폴더 별도 생성
            videoFramesDir = File(currentSessionDir, "video_sequence_$sessionTimeStamp").apply {
                if (!exists()) mkdirs()
            }
            frameCounter = 0
            isSessionActive = true
            
            // 첫 세션 헤더(메타데이터) 기록
            val header = JSONObject().apply {
                put("type", "session_start")
                put("timestamp", System.currentTimeMillis())
                put("date", Date().toString())
                put("video_sequence_dir", videoFramesDir?.name)
            }
            writeLine(header.toString())
            return currentFile?.absolutePath
        } catch (e: Exception) {
            e.printStackTrace()
            isSessionActive = false
        }
        return null
    }

    fun logFrame(result: FaceLandmarkerResult?, score: Int, state: String) {
        if (!isSessionActive || fileOutputStream == null) return

        try {
            val logObj = JSONObject().apply {
                put("timestamp", System.currentTimeMillis())
                put("score", score)
                put("state", state)
                put("frame_index", frameCounter)
                
                if (result != null && result.faceLandmarks().isNotEmpty()) {
                    val landmarks = result.faceLandmarks()[0]
                    
                    // 분석에 도움이 되는 핵심 랜드마크들만 샘플링하여 크기 최적화
                    val keyIndices = listOf(33, 133, 159, 145, 362, 263, 386, 374, 468, 473)
                    val landmarkArray = JSONArray()
                    
                    for (index in keyIndices) {
                        if (index < landmarks.size) {
                            val lm = landmarks[index]
                            val lmJson = JSONObject().apply {
                                put("index", index)
                                put("x", lm.x())
                                put("y", lm.y())
                                put("z", lm.z())
                            }
                            landmarkArray.put(lmJson)
                        }
                    }
                    put("key_landmarks", landmarkArray)
                } else {
                    put("face_detected", false)
                }
            }
            writeLine(logObj.toString())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun logVideoFrame(bitmap: Bitmap) {
        if (!isSessionActive || videoFramesDir == null) return
        
        val currentFrameIndex = frameCounter++
        val targetDir = videoFramesDir ?: return
        
        // 메인 UI 스레드 지연 방지를 위해 단일 스레드 Executor로 비동기 파일 저장 실행
        ioExecutor.execute {
            try {
                val frameFile = File(targetDir, "frame_${String.format("%05d", currentFrameIndex)}.jpg")
                val fos = FileOutputStream(frameFile)
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, fos)
                fos.flush()
                fos.close()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun stopSession() {
        if (!isSessionActive) return
        val context = appContext ?: return
        val sessionDir = currentSessionDir ?: return
        val timeStamp = sessionTimeStamp
        
        try {
            val footer = JSONObject().apply {
                put("type", "session_end")
                put("timestamp", System.currentTimeMillis())
                put("total_frames", frameCounter)
            }
            writeLine(footer.toString())
            fileOutputStream?.flush()
            fileOutputStream?.close()
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            fileOutputStream = null
            currentFile = null
            videoFramesDir = null
            isSessionActive = false
            currentSessionDir = null
        }
        
        ioExecutor.execute {
            try {
                val dateStr = timeStamp.substring(0, 8)
                val targetDateDir = File(getLogsDir(context), dateStr)
                if (!targetDateDir.exists()) targetDateDir.mkdirs()
                
                val finalSessionDir = File(targetDateDir, sessionDir.name)
                sessionDir.copyRecursively(finalSessionDir, overwrite = true)
                sessionDir.deleteRecursively()
                
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(
                        context,
                        "🛠️ 집중도 로그 저장 완료 (일일 저장소)\n[집중도 분석] 탭에서 내보내기 버튼으로 추출하세요.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                android.util.Log.e("GazeDataLogger", "백데이터 배출 중 오류 발생", e)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, "⚠️ 오류: ${e.localizedMessage ?: "백데이터 배출 실패"}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun writeLine(line: String) {
        try {
            fileOutputStream?.write((line + "\n").toByteArray())
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // --- ZIP 압축 헬퍼 메서드 ---
    private fun zipFolder(sourceFolder: File, zipFile: File) {
        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            zipFileOrFolder(sourceFolder, sourceFolder, zos)
        }
    }
    
    private fun zipFileOrFolder(rootFolder: File, sourceFile: File, zos: ZipOutputStream) {
        if (sourceFile.isDirectory) {
            val files = sourceFile.listFiles() ?: return
            for (file in files) {
                zipFileOrFolder(rootFolder, file, zos)
            }
        } else {
            val entryName = sourceFile.relativeTo(rootFolder).path
            val entry = ZipEntry(entryName)
            zos.putNextEntry(entry)
            sourceFile.inputStream().use { input ->
                input.copyTo(zos)
            }
            zos.closeEntry()
        }
    }
}

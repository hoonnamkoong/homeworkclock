import os
import re

filepath = 'app/src/main/java/com/homework/clock/ml/GazeDataLogger.kt'
with open(filepath, 'r', encoding='utf-8') as f:
    content = f.read()

# Change shareAllFiles
share_replacement = """    fun shareAllFiles(context: Context) {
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
    }"""

content = re.sub(r'    fun shareAllFiles\(context: Context\) \{.*?\n    \}\n', share_replacement + '\n', content, flags=re.DOTALL)

# Modify stopSession to move instead of zip
stop_replacement = """        ioExecutor.execute {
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
                        "🛠️ 집중도 로그 저장 완료 (일일 저장소)\\n[집중도 분석] 탭에서 내보내기 버튼으로 추출하세요.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            } catch (e: Exception) {
                android.util.Log.e("GazeDataLogger", "백데이터 배출 중 오류 발생", e)
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(context, "⚠️ 오류: ", Toast.LENGTH_LONG).show()
                }
            }
        }"""

content = re.sub(r'        // 백그라운드 스레드에서 파일 ZIP 압축 및 앱 전용 저장소로 배출.*?\} catch \(e: Exception\) \{.*?\}\n        \}', stop_replacement, content, flags=re.DOTALL)

# Change getSavedFiles to count sessions instead of zip files
saved_files_replacement = """    fun getSavedFiles(context: Context): List<File> {
        val dir = getLogsDir(context)
        val dateDirs = dir.listFiles { f -> f.isDirectory } ?: emptyArray()
        return dateDirs.flatMap { it.listFiles()?.toList() ?: emptyList() }.sortedByDescending { it.lastModified() }
    }"""

content = re.sub(r'    fun getSavedFiles\(context: Context\): List<File> \{.*?\}', saved_files_replacement, content, flags=re.DOTALL)

with open(filepath, 'w', encoding='utf-8') as f:
    f.write(content)

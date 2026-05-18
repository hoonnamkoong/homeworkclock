package com.homework.clock.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.homework.clock.data.ConcentrationRecord
import com.homework.clock.ui.components.HcCard
import com.homework.clock.ui.theme.*
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit
) {
    val records by viewModel.allRecords.collectAsState()
    val averageScore = if (records.isEmpty()) 0 else records.map { it.score }.average().toInt()

    Scaffold(
        containerColor = BgPrimary,
        topBar = {
            TopAppBar(
                title = { Text("집중도 기록", color = TextPrimary, fontSize = 20.sp, fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back", tint = TextPrimary)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BgPrimary)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
        ) {
            // 요약 카드
            HcCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("전체 평균 집중도", color = TextSecondary, fontSize = 14.sp)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("$averageScore 점", color = TextPrimary, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    }
                    // 점수에 따른 상태 색상 원
                    val indicatorColor = when {
                        averageScore >= 80 -> FocusGreen
                        averageScore >= 60 -> FocusYellow
                        else -> FocusRed
                    }
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .background(indicatorColor, RoundedCornerShape(12.dp))
                    )
                }
            }

            Text("상세 기록", color = TextSecondary, fontSize = 14.sp, modifier = Modifier.padding(bottom = 12.dp))

            if (records.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text("아직 저장된 기록이 없습니다.", color = TextSecondary, fontSize = 16.sp)
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    items(records) { record ->
                        RecordItem(record)
                    }
                }
            }
        }
    }
}

@Composable
fun RecordItem(record: ConcentrationRecord) {
    val dateFormat = SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.getDefault())
    val dateStr = dateFormat.format(Date(record.timestamp))

    Surface(
        color = BgCardElevated,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(record.subject, color = TextPrimary, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text(dateStr, color = TextSecondary, fontSize = 12.sp)
            }
            
            Row(verticalAlignment = Alignment.CenterVertically) {
                val scoreColor = when {
                    record.score >= 80 -> FocusGreen
                    record.score >= 60 -> FocusYellow
                    else -> FocusRed
                }
                Text("${record.score}점", color = scoreColor, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(modifier = Modifier.width(8.dp))
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .background(scoreColor, RoundedCornerShape(6.dp))
                )
            }
        }
    }
}

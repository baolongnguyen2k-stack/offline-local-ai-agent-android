package vn.offlineai.agent.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Style
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import vn.offlineai.agent.core.AgentSettings
import vn.offlineai.agent.data.VocabCardEntity
import vn.offlineai.agent.english.ChatTurn
import vn.offlineai.agent.english.PronunciationScore
import vn.offlineai.agent.english.RoleplayTopic
import vn.offlineai.agent.ui.theme.AgentAmber
import vn.offlineai.agent.ui.theme.AgentCyan
import vn.offlineai.agent.ui.theme.AgentEmerald
import vn.offlineai.agent.ui.theme.AgentEmeraldSoft
import vn.offlineai.agent.ui.theme.AgentIndigo
import vn.offlineai.agent.ui.theme.AgentSurfaceElevated

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EnglishCoachTabContent(
    settings: AgentSettings,
    vocabCards: List<VocabCardEntity>,
    chatHistory: List<ChatTurn>,
    lastPronunciationScore: PronunciationScore?,
    onSelectTopic: (RoleplayTopic) -> Unit,
    onSendChat: (RoleplayTopic, String) -> Unit,
    onSpeakEnglish: (String) -> Unit,
    onStartSpeechRecognition: (targetSentence: String) -> Unit,
    onAddVocab: (word: String, ipa: String, meaningVi: String, exampleEn: String) -> Unit,
    onReviewFlashcard: (VocabCardEntity, Boolean) -> Unit,
    onDeleteVocab: (VocabCardEntity) -> Unit,
    onUpdateStudyConfig: (reminderEnabled: Boolean, hour: Int, accent: String, rate: Float) -> Unit,
    onSend5WordsPreviewNow: () -> Unit
) {
    var subTab by rememberSaveable { mutableIntStateOf(0) }
    var currentTopic by rememberSaveable { mutableStateOf(RoleplayTopic.DAILY_LIFE) }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Thanh chuyển 3 chế độ học Tiếng Anh
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(13.dp))
                .background(AgentSurfaceElevated)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val tabs = listOf("💬 Giao tiếp AI", "🗂️ Flashcard IPA", "🎙️ Phát âm & 20h")
            tabs.forEachIndexed { index, label ->
                val selected = subTab == index
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (selected) AgentIndigo.copy(alpha = 0.28f) else Color.Transparent)
                        .clickable { subTab = index }
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) Color(0xFFE0E7FF) else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        when (subTab) {
            0 -> RoleplaySection(
                currentTopic = currentTopic,
                chatHistory = chatHistory,
                onSelectTopic = {
                    currentTopic = it
                    onSelectTopic(it)
                },
                onSendChat = { msg -> onSendChat(currentTopic, msg) },
                onSpeakEnglish = onSpeakEnglish
            )

            1 -> FlashcardIpaSection(
                vocabCards = vocabCards,
                onSpeakEnglish = onSpeakEnglish,
                onReviewFlashcard = onReviewFlashcard,
                onAddVocab = onAddVocab,
                onDeleteVocab = onDeleteVocab
            )

            2 -> PronunciationAndScheduleSection(
                settings = settings,
                vocabCards = vocabCards,
                lastScore = lastPronunciationScore,
                onSpeakEnglish = onSpeakEnglish,
                onStartSpeechRecognition = onStartSpeechRecognition,
                onUpdateStudyConfig = onUpdateStudyConfig,
                onSend5WordsPreviewNow = onSend5WordsPreviewNow
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoleplaySection(
    currentTopic: RoleplayTopic,
    chatHistory: List<ChatTurn>,
    onSelectTopic: (RoleplayTopic) -> Unit,
    onSendChat: (String) -> Unit,
    onSpeakEnglish: (String) -> Unit
) {
    var userDraft by rememberSaveable { mutableStateOf("") }

    ProCard(
        title = "Luyện giao tiếp Roleplay & Sửa ngữ pháp",
        subtitle = "Chat tiếng Anh trực tiếp với Offline AI • Tự động bắt lỗi ngữ pháp & gợi ý câu tự nhiên.",
        icon = Icons.Default.AutoAwesome,
        accentColor = AgentIndigo
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            RoleplayTopic.entries.forEach { topic ->
                FilterChip(
                    selected = currentTopic == topic,
                    onClick = { onSelectTopic(topic) },
                    label = { Text(topic.titleVi, fontSize = 11.5.sp) }
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            chatHistory.takeLast(8).forEach { turn ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (turn.isUser) Color(0xFF064E3B).copy(alpha = 0.55f)
                            else AgentSurfaceElevated
                        )
                        .padding(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = if (turn.isUser) "Bạn" else "🇬🇧 AI English Coach",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (turn.isUser) AgentEmeraldSoft else AgentIndigo,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onSpeakEnglish(turn.textEn) },
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.VolumeUp,
                                contentDescription = "Nghe mẫu",
                                tint = AgentCyan,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    Text(
                        text = turn.textEn,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Medium
                    )

                    if (turn.grammarFix.isNotBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "✓ Ngữ pháp: ${turn.grammarFix}",
                            fontSize = 11.5.sp,
                            color = Color(0xFFFDE68A)
                        )
                    }
                    if (turn.naturalSuggestion.isNotBlank()) {
                        Spacer(modifier = Modifier.height(3.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "✨ Câu tự nhiên: \"${turn.naturalSuggestion}\"",
                                fontSize = 11.5.sp,
                                color = AgentEmeraldSoft,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "🔊 Nghe",
                                fontSize = 11.sp,
                                color = AgentCyan,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.clickable { onSpeakEnglish(turn.naturalSuggestion) }
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = userDraft,
                onValueChange = { userDraft = it },
                placeholder = { Text("Nhập câu tiếng Anh (vd: Yesterday I go to office)...", fontSize = 12.sp) },
                modifier = Modifier.weight(1f),
                maxLines = 3
            )
            Button(
                onClick = {
                    if (userDraft.isNotBlank()) {
                        onSendChat(userDraft)
                        userDraft = ""
                    }
                }
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Gửi", modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun FlashcardIpaSection(
    vocabCards: List<VocabCardEntity>,
    onSpeakEnglish: (String) -> Unit,
    onReviewFlashcard: (VocabCardEntity, Boolean) -> Unit,
    onAddVocab: (String, String, String, String) -> Unit,
    onDeleteVocab: (VocabCardEntity) -> Unit
) {
    var cardIndex by remember { mutableIntStateOf(0) }
    var flipped by remember { mutableStateOf(false) }

    var newWord by rememberSaveable { mutableStateOf("") }
    var newIpa by rememberSaveable { mutableStateOf("") }
    var newMeaning by rememberSaveable { mutableStateOf("") }
    var newExample by rememberSaveable { mutableStateOf("") }

    if (vocabCards.isNotEmpty()) {
        val safeIdx = cardIndex.coerceIn(0, vocabCards.lastIndex)
        val activeCard = vocabCards[safeIdx]

        ProCard(
            title = "Ôn tập Flashcard & Phiên âm IPA",
            subtitle = "Thẻ ${safeIdx + 1}/${vocabCards.size} • Hộp nhớ Box ${activeCard.boxLevel}/5 (Chạm thẻ để lật nghĩa)",
            icon = Icons.Default.Style,
            accentColor = AgentEmerald
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(
                        Brush.linearGradient(
                            colors = listOf(Color(0xFF131E36), Color(0xFF0B2926))
                        )
                    )
                    .border(1.dp, AgentCyan.copy(alpha = 0.4f), RoundedCornerShape(16.dp))
                    .clickable { flipped = !flipped }
                    .padding(20.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = activeCard.wordOrPhrase,
                        fontSize = 23.sp,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = activeCard.ipa,
                        fontSize = 15.sp,
                        color = AgentCyan,
                        fontFamily = FontFamily.Monospace
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(onClick = { onSpeakEnglish(activeCard.wordOrPhrase) }) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Nghe phát âm", fontSize = 12.sp)
                    }

                    if (flipped) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 10.dp))
                        Text(
                            text = activeCard.meaningVi,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = AgentEmeraldSoft,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "\"${activeCard.exampleEn}\"",
                            fontSize = 12.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.clickable { onSpeakEnglish(activeCard.exampleEn) }
                        )
                    } else {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "👆 Chạm vào thẻ để xem nghĩa tiếng Việt & câu ví dụ",
                            fontSize = 11.5.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        onReviewFlashcard(activeCard, false)
                        flipped = false
                        cardIndex = (safeIdx + 1) % vocabCards.size
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Chưa nhớ (10p)", fontSize = 12.sp, color = AgentAmber)
                }
                Button(
                    onClick = {
                        onReviewFlashcard(activeCard, true)
                        flipped = false
                        cardIndex = (safeIdx + 1) % vocabCards.size
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AgentEmerald),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Đã thuộc (+Box)", fontSize = 12.sp)
                }
            }
        }
    }

    // Thêm từ vựng mới vào SQLite
    ProCard(
        title = "Thêm Từ vựng / Cụm từ mới (${vocabCards.size} từ)",
        subtitle = "Tự động điền IPA nếu có trong từ điển tích hợp hoặc nhập tùy ý.",
        icon = Icons.Default.Add,
        accentColor = AgentCyan
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = newWord,
                onValueChange = { newWord = it },
                label = { Text("Từ / Cụm từ *") },
                singleLine = true,
                modifier = Modifier.weight(1.2f)
            )
            OutlinedTextField(
                value = newIpa,
                onValueChange = { newIpa = it },
                label = { Text("IPA (/.../)") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            value = newMeaning,
            onValueChange = { newMeaning = it },
            label = { Text("Nghĩa tiếng Việt") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))
        OutlinedTextField(
            value = newExample,
            onValueChange = { newExample = it },
            label = { Text("Câu ví dụ tiếng Anh") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(8.dp))
        Button(
            onClick = {
                if (newWord.isNotBlank()) {
                    onAddVocab(newWord, newIpa, newMeaning, newExample)
                    newWord = ""
                    newIpa = ""
                    newMeaning = ""
                    newExample = ""
                }
            }
        ) {
            Text("Lưu vào Sổ từ Flashcard")
        }

        Spacer(modifier = Modifier.height(10.dp))
        vocabCards.take(8).forEach { item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("${item.wordOrPhrase}  ${item.ipa}", fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                    Text("${item.meaningVi} • Box ${item.boxLevel}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { onSpeakEnglish(item.wordOrPhrase) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = AgentCyan, modifier = Modifier.size(16.dp))
                }
                IconButton(onClick = { onDeleteVocab(item) }, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun PronunciationAndScheduleSection(
    settings: AgentSettings,
    vocabCards: List<VocabCardEntity>,
    lastScore: PronunciationScore?,
    onSpeakEnglish: (String) -> Unit,
    onStartSpeechRecognition: (String) -> Unit,
    onUpdateStudyConfig: (Boolean, Int, String, Float) -> Unit,
    onSend5WordsPreviewNow: () -> Unit
) {
    var practiceSentence by rememberSaveable {
        mutableStateOf(
            vocabCards.firstOrNull()?.exampleEn
                ?: "Thank you for giving me this great opportunity."
        )
    }

    ProCard(
        title = "Luyện Nghe TTS & Chấm điểm Phát âm",
        subtitle = "Hỗ trợ giọng Anh-Mỹ (en-US) & Anh-Anh (en-GB), tốc độ đọc 0.7x – 1.2x.",
        icon = Icons.Default.Mic,
        accentColor = AgentCyan
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = settings.englishAccent == "en-US",
                onClick = {
                    onUpdateStudyConfig(
                        settings.englishReminderEnabled,
                        settings.englishReminderHour,
                        "en-US",
                        settings.englishSpeechRate
                    )
                },
                label = { Text("🇺🇸 Giọng Mỹ (en-US)", fontSize = 12.sp) }
            )
            FilterChip(
                selected = settings.englishAccent == "en-GB",
                onClick = {
                    onUpdateStudyConfig(
                        settings.englishReminderEnabled,
                        settings.englishReminderHour,
                        "en-GB",
                        settings.englishSpeechRate
                    )
                },
                label = { Text("🇬🇧 Giọng Anh (en-GB)", fontSize = 12.sp) }
            )
        }

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Tốc độ đọc mẫu: ${"%.2f".format(settings.englishSpeechRate)}x",
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium
        )
        Slider(
            value = settings.englishSpeechRate,
            onValueChange = { newRate ->
                onUpdateStudyConfig(
                    settings.englishReminderEnabled,
                    settings.englishReminderHour,
                    settings.englishAccent,
                    newRate
                )
            },
            valueRange = 0.7f..1.2f
        )

        OutlinedTextField(
            value = practiceSentence,
            onValueChange = { practiceSentence = it },
            label = { Text("Câu mẫu luyện phát âm") },
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedButton(
                onClick = { onSpeakEnglish(practiceSentence) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Nghe mẫu", fontSize = 12.5.sp)
            }
            Button(
                onClick = { onStartSpeechRecognition(practiceSentence) },
                modifier = Modifier.weight(1f)
            ) {
                Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Đọc chấm điểm", fontSize = 12.5.sp)
            }
        }

        if (lastScore != null) {
            Spacer(modifier = Modifier.height(10.dp))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AgentSurfaceElevated)
                    .padding(12.dp)
            ) {
                Text(
                    text = "Độ khớp phát âm: ${lastScore.accuracyPercent}%",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (lastScore.accuracyPercent >= 80) AgentEmeraldSoft else AgentAmber
                )
                Text("Máy nghe được: \"${lastScore.spokenText}\"", fontSize = 12.sp)
                Text(lastScore.feedbackVi, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }

    ProCard(
        title = "Nhắc lịch học tự động 20:00 & Focus Mode",
        subtitle = "Mặc định học 2 tiếng mỗi tối (20:00–22:00), tự bật Focus Mode & gửi 5 từ vựng ngẫu nhiên.",
        icon = Icons.Default.School,
        accentColor = AgentEmerald
    ) {
        ProToggleRow(
            title = "Nhắc lịch học lúc ${"%02d:00".format(settings.englishReminderHour)} mỗi tối",
            subtitle = "Tự động kích hoạt Focus Mode chống làm phiền và gửi 5 từ vựng ôn nhanh.",
            checked = settings.englishReminderEnabled,
            onCheckedChange = { enabled ->
                onUpdateStudyConfig(
                    enabled,
                    settings.englishReminderHour,
                    settings.englishAccent,
                    settings.englishSpeechRate
                )
            }
        )
        Spacer(modifier = Modifier.height(8.dp))
        OutlinedButton(onClick = onSend5WordsPreviewNow) {
            Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Gửi thử thông báo 5 từ vựng ôn nhanh ngay", fontSize = 12.sp)
        }
    }
}

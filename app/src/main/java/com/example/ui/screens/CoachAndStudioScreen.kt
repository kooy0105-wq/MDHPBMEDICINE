package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.CoachMessage
import com.example.data.StudioAspectRatio
import com.example.data.UiState
import com.example.ui.components.MedicalDisclaimerCard
import com.example.ui.theme.VerdigrisPrimary
import com.example.viewmodel.BpViewModel
import com.example.viewmodel.ImageStudioUiState

@Composable
fun CoachAndStudioScreen(viewModel: BpViewModel) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("coach_studio_tabs")
            ) {
                SegmentedButton(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    modifier = Modifier.testTag("tab_ai_coach")
                ) {
                    Text("쥐룡 AI 코치")
                }
                SegmentedButton(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    modifier = Modifier.testTag("tab_image_studio")
                ) {
                    Text("건강 카드 스튜디오")
                }
            }

            Spacer(Modifier.height(12.dp))

            if (selectedTab == 0) {
                AiCoachPane(viewModel = viewModel, modifier = Modifier.weight(1f))
            } else {
                WellnessImageStudioPane(viewModel = viewModel, modifier = Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AiCoachPane(
    viewModel: BpViewModel,
    modifier: Modifier = Modifier
) {
    val chatState by viewModel.chatState.collectAsStateWithLifecycle()
    val streamingReply by viewModel.streamingCoachReply.collectAsStateWithLifecycle()
    val isResponding by viewModel.isCoachResponding.collectAsStateWithLifecycle()
    var inputText by rememberSaveable { mutableStateOf("") }
    val listState = rememberLazyListState()

    val messages = (chatState as? UiState.Success)?.data.orEmpty()

    LaunchedEffect(messages.size, streamingReply) {
        val targetIndex = (messages.size + if (streamingReply != null) 1 else 0).coerceAtLeast(1) - 1
        if (targetIndex >= 0) {
            listState.animateScrollToItem(targetIndex)
        }
    }

    val quickPrompts = remember {
        listOf(
            "내 최근 혈압 추이를 쉽게 해석해줘",
            "아침 기상 후 혈압 올바른 측정 자세는?",
            "혈압 관리에 좋은 저염식 식단 팁",
            "수축기·이완기 차이가 크면 주의할 점은?"
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "쥐룡 AI 혈압 건강 코치",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            if (messages.isNotEmpty()) {
                IconButton(
                    onClick = viewModel::clearCoachHistory,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("clear_coach_chat_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.DeleteSweep,
                        contentDescription = "대화 기록 지우기",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (messages.isEmpty() && streamingReply == null) {
                item(key = "welcome_coach") {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "안녕하세요! 쥐룡 AI 혈압 코치입니다.",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = VerdigrisPrimary
                            )
                            Text(
                                text = "저장하신 혈압 기록을 바탕으로 궁금한 점을 질문해 보세요.",
                                style = MaterialTheme.typography.bodyMedium
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                quickPrompts.forEachIndexed { idx, prompt ->
                                    AssistChip(
                                        onClick = { viewModel.sendCoachMessage(prompt) },
                                        label = { Text(prompt) },
                                        modifier = Modifier.testTag("coach_quick_prompt_$idx")
                                    )
                                }
                            }
                        }
                    }
                }
            }

            items(messages, key = { it.id }) { msg ->
                ChatBubble(message = msg)
            }

            if (streamingReply != null) {
                item(key = "streaming_bubble") {
                    ChatBubble(
                        message = CoachMessage(
                            id = "streaming",
                            role = "model",
                            text = streamingReply!!.ifBlank { "답변을 작성하고 있습니다..." }
                        )
                    )
                }
            }
        }

        MedicalDisclaimerCard(modifier = Modifier.padding(vertical = 6.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                placeholder = { Text("혈압·식단·측정법 무엇이든 물어보세요") },
                singleLine = true,
                modifier = Modifier
                    .weight(1f)
                    .testTag("coach_message_input")
            )
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(52.dp)
            ) {
                IconButton(
                    onClick = {
                        val msg = inputText.trim()
                        if (msg.isNotEmpty()) {
                            inputText = ""
                            viewModel.sendCoachMessage(msg)
                        }
                    },
                    enabled = !isResponding && inputText.isNotBlank(),
                    modifier = Modifier.testTag("coach_send_button")
                ) {
                    if (isResponding) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = "메시지 전송",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(message: CoachMessage) {
    val isUser = message.role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Surface(
            color = if (isUser) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
            contentColor = if (isUser) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(
                topStart = 18.dp,
                topEnd = 18.dp,
                bottomStart = if (isUser) 18.dp else 4.dp,
                bottomEnd = if (isUser) 4.dp else 18.dp
            ),
            border = if (isUser) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
            modifier = Modifier.widthIn(max = 520.dp)
        ) {
            Text(
                text = message.text,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WellnessImageStudioPane(
    viewModel: BpViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val studioState by viewModel.imageStudioState.collectAsStateWithLifecycle()
    val aspectRatio by viewModel.studioAspectRatio.collectAsStateWithLifecycle()
    val referenceBitmap by viewModel.studioReferenceBitmap.collectAsStateWithLifecycle()

    var promptText by rememberSaveable {
        mutableStateOf("청동 기어와 에메랄드 빛 스팀펑크 스타일의 귀여운 쥐룡 캐릭터가 건강한 혈압 습관을 응원하는 따뜻한 일러스트 포스터")
    }

    val refPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri: Uri? ->
        if (uri != null) {
            val bmp = decodeScaledBitmapFromUri(context, uri, maxDim = 1024)
            viewModel.setStudioReferenceBitmap(bmp)
        }
    }

    val presetPrompts = remember {
        listOf(
            "쥐룡 건강 응원 카드" to "청동 기어와 녹청색 배경 속 귀여운 쥐룡 마스코트가 하트와 혈압계를 들고 건강을 응원하는 깔끔한 일러스트",
            "저염 건강 식단 일러스트" to "신선한 채소, 아보카도, 연어, 견과류가 정갈하게 담긴 고혈압 예방 저염식 건강 식탁 탑뷰 일러스트",
            "아침 산책 힐링 포스터" to "상쾌한 아침 공원 햇살 아래 평온하게 걷는 심혈관 건강 힐링 수채화 스타일 포스터"
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Filled.Image, contentDescription = null, tint = VerdigrisPrimary)
                    Text(
                        text = "쥐룡 AI 건강 카드·이미지 스튜디오",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    presetPrompts.forEachIndexed { idx, (label, prompt) ->
                        AssistChip(
                            onClick = { promptText = prompt },
                            label = { Text(label) },
                            modifier = Modifier.testTag("studio_preset_$idx")
                        )
                    }
                }

                OutlinedTextField(
                    value = promptText,
                    onValueChange = { promptText = it },
                    label = { Text("이미지 생성 / 편집 프롬프트") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("studio_prompt_input")
                )

                Text(
                    text = "화면 비율 선택",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StudioAspectRatio.entries.forEach { ratio ->
                        FilterChip(
                            selected = aspectRatio == ratio,
                            onClick = { viewModel.selectStudioAspectRatio(ratio) },
                            label = { Text(ratio.label) },
                            modifier = Modifier.testTag("aspect_ratio_${ratio.label}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = {
                            refPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("studio_pick_reference_button")
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (referenceBitmap == null) "편집할 사진 추가 (선택)" else "참고 사진 변경")
                    }
                    if (referenceBitmap != null) {
                        IconButton(
                            onClick = { viewModel.setStudioReferenceBitmap(null) },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "참고 사진 제거")
                        }
                    }
                }

                referenceBitmap?.let { refBmp ->
                    Image(
                        bitmap = refBmp.asImageBitmap(),
                        contentDescription = "편집 참고 사진",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(140.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                }

                Button(
                    onClick = { viewModel.generateWellnessCard(promptText) },
                    enabled = studioState !is ImageStudioUiState.Loading,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .testTag("generate_studio_image_button")
                ) {
                    if (studioState is ImageStudioUiState.Loading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = MaterialTheme.colorScheme.onPrimary,
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("이미지 생성 중...")
                    } else {
                        Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (referenceBitmap != null) "AI 이미지 편집하기" else "AI 건강 카드 생성하기")
                    }
                }
            }
        }

        when (val state = studioState) {
            is ImageStudioUiState.Idle -> {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "원하는 비율과 프롬프트를 선택한 뒤 생성 버튼을 누르면 맞춤형 쥐룡 건강 카드 이미지를 만들어 드립니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }

            is ImageStudioUiState.Loading -> {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        CircularProgressIndicator(color = VerdigrisPrimary)
                        Text(
                            text = "쥐룡 AI가 고해상도 이미지를 생성하고 있습니다...",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "이미지 합성에 약 30~60초가 소요될 수 있습니다.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            is ImageStudioUiState.Success -> {
                Card(
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "생성 완료 (${aspectRatio.label})",
                            style = MaterialTheme.typography.labelLarge,
                            color = VerdigrisPrimary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        Image(
                            bitmap = state.bitmap.asImageBitmap(),
                            contentDescription = "생성된 쥐룡 건강 카드 이미지",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                        )
                    }
                }
            }

            is ImageStudioUiState.Error -> {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.message,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
        }
    }
}

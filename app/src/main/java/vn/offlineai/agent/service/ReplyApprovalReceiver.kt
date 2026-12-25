package vn.offlineai.agent.service

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import vn.offlineai.agent.core.AgentLogBus

/**
 * BroadcastReceiver xử lý thao tác duyệt trước (Human-in-the-loop) của người dùng
 * khi bấm nút [GỬI] hoặc [BỎ QUA] trên thông báo xác nhận trả lời tự động.
 */
class ReplyApprovalReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val approvalId = intent.getIntExtra(EXTRA_APPROVAL_ID, -1)
        if (approvalId < 0) return

        // Đóng thông báo duyệt ngay sau khi người dùng bấm nút
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancel(approvalId)

        val draft = NotificationReplyService.consumePendingApproval(approvalId) ?: return

        when (action) {
            ACTION_APPROVE_REPLY -> {
                NotificationReplyService.dispatchReplyAction(
                    context = context.applicationContext,
                    pkg = draft.packageName,
                    sender = draft.sender,
                    replyText = draft.replyText,
                    action = draft.action,
                    remoteInputs = draft.remoteInputs,
                    actionTitle = draft.actionTitle,
                    approvedByHuman = true
                )
            }
            ACTION_DISMISS_REPLY -> {
                AgentLogBus.info(
                    "HumanApproval",
                    "Người dùng đã chọn [BỎ QUA] phản hồi tới '${draft.sender}' (${draft.packageName})."
                )
            }
        }
    }

    companion object {
        const val ACTION_APPROVE_REPLY = "vn.offlineai.agent.ACTION_APPROVE_REPLY"
        const val ACTION_DISMISS_REPLY = "vn.offlineai.agent.ACTION_DISMISS_REPLY"
        const val EXTRA_APPROVAL_ID = "extra_approval_id"
    }
}

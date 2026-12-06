package com.zerowave.ptt.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerowave.ptt.ui.theme.CyanPulse
import com.zerowave.ptt.ui.theme.ObsidianBg
import com.zerowave.ptt.ui.theme.SurfaceDark
import com.zerowave.ptt.ui.theme.TextMuted
import com.zerowave.ptt.ui.theme.TextPrimary

@Composable
fun CallsignSetupDialog(
    initialCallsign: String,
    onConfirm: (String) -> Unit
) {
    var text by remember { mutableStateOf(initialCallsign) }

    AlertDialog(
        onDismissRequest = {},
        containerColor = SurfaceDark,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text(
                text = "Set Ephemeral Callsign",
                color = TextPrimary,
                fontWeight = FontWeight.Bold,
                fontSize = 20.sp
            )
        },
        text = {
            Column {
                Text(
                    text = "Stored only in RAM. Disappears completely when you close or burn the session.",
                    color = TextMuted,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(14.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 20) text = it },
                    label = { Text("Your Callsign") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(text) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = CyanPulse,
                    contentColor = ObsidianBg
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Go Live on LAN", fontWeight = FontWeight.Bold)
            }
        }
    )
}

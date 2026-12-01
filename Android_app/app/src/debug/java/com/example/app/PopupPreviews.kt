package com.example.app

/* Previews: pop-ups. See ReBandPreviews.kt for how to use these files. */

import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.example.app.ui.exercise.EndSessionDialog
import com.example.app.ui.exercise.LeaveSessionDialog
import com.example.app.ui.exercise.SetStoppedEarlyDialog
import com.example.app.ui.pairing.EditNameDialog
import com.example.app.ui.pairing.RemovePatientDialog

// Other pop-ups (log out, new code, approve or reject a request, remove a clinician) open from
// their own button: start Interactive Mode on that screen's preview and tap it.

@Preview(name = "Pop-up – Leave session", heightDp = 600, widthDp = 400)
@Composable fun PopupLeave() = Screen { LeaveSessionDialog({}, {}) }

@Preview(name = "Pop-up – Set stopped early", heightDp = 600, widthDp = 400)
@Composable fun PopupStoppedEarly() = Screen { SetStoppedEarlyDialog(afterSet1.copy(repCount = 3), {}, {}) }

@Preview(name = "Pop-up – End session between sets", heightDp = 600, widthDp = 400)
@Composable fun PopupEnd() = Screen { EndSessionDialog(afterSet1, {}, {}) }

@Preview(name = "Pop-up – Edit name", heightDp = 600, widthDp = 400)
@Composable fun PopupEditName() = Screen { EditNameDialog("Sara", saving = false, error = null, onSave = {}, onDismiss = {}) }

@Preview(name = "Pop-up – Remove patient", heightDp = 600, widthDp = 400)
@Composable fun PopupRemovePatient() = Screen { RemovePatientDialog(samplePatient, {}, {}) }

@Preview(name = "Pop-up – Switch clinicians", heightDp = 1100)
@Composable fun PopupSwitchClinician() = ConfirmPreview(linked.copy(pending = sampleLookup, switchFrom = "Dr. Morgan"))

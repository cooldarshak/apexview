import pathlib
import unittest

ROOT=pathlib.Path(__file__).resolve().parents[1]/"app/src/main/java/app/apexview"

class PhoneFeedbackTests(unittest.TestCase):
    def test_renderer_status_stacked_and_apply_closes_viewer(self):
        s=(ROOT/"Sheets.kt").read_text()
        self.assertIn('SettingsSubheading("Last recorded activation")',s)
        self.assertIn('SettingsHint(s.planJRuntimeStatus)',s)
        self.assertNotIn('SettingRow("Last recorded activation",s.planJRuntimeStatus)',s)
        self.assertIn('if(s.applyPlanJSelection(draft)&&closeViewerOnApply)',s)
        self.assertIn('Apply with compatible docked layout',s)

    def test_saved_toast_follows_seal_and_flush(self):
        s=(ROOT/"DiagnosticLogs.kt").read_text()
        start=s.index('val saved=sealBatteryLocked(context,true)')
        flush=s.index('flushSummariesLocked(context,token)',start)
        toast=s.index('recording complete. Saved in Download/Pitwall.',flush)
        self.assertLess(start,flush)
        self.assertLess(flush,toast)
        self.assertIn('val flushed=saved && runCatching',s)
        self.assertIn('return result.isSuccess && sealed',s)

    def test_layout_opt_in_preserves_decoder_and_guards(self):
        s=(ROOT/"AppState.kt").read_text().split('internal fun preparePlanJDockedLayout():Boolean {',1)[1].split('fun chooseTowerReserve',1)[0]
        for required in ['chooseLayout(LayoutMode.CUSTOM)','chooseSnap(false)','chooseMapReserve(true)','chooseTowerReserve(true)','chooseOverlayLayoutMode(OverlayLayoutMode.DOCKED)','mapLocked=true;towerLocked=true','requestOverlayLayout()']:
            self.assertIn(required,s)
        self.assertNotIn('chooseDecoderMode',s)
        self.assertNotIn('updateSubtitles',s)
        self.assertNotIn('toggleRadio()',s)
        guard=(ROOT/"PlanJRenderScope.kt").read_text()
        for reason in ['MAP_OVERLAP','VIDEO_OVERLAP','CAPTION_Z_ORDER_UNVERIFIED','LEGACY_SURFACE_REQUIRES_OPAQUE_DOCKED_TOWER']:
            self.assertIn(reason,guard)

    def test_named_hwui_uses_embedded_real_draw_commit(self):
        host=(ROOT/"PlanJEmbeddedHwui.kt").read_text()
        tower=(ROOT/"Laptop.kt").read_text()
        self.assertIn('PlanJEmbeddedHwui("tower",scene,"HWUI"',tower)
        self.assertIn('LocalPlanJHostedDrawProof provides drawProof',host)
        self.assertIn('registerFrameCommitCallback',host)
        self.assertIn('if(proof.ready)',host)
        self.assertNotIn('SurfaceView(',host)
    def test_shizuku_service_is_scoped_and_optional(self):
        service=(ROOT/"PitwallShellDiagnosticsService.kt").read_text()
        client=(ROOT/"ShizukuDiagnostics.kt").read_text()
        logs=(ROOT/"DiagnosticLogs.kt").read_text()
        self.assertIn('Binder.getCallingUid()==appUid',service)
        self.assertIn('android.os.Process.myUid()==2000',service)
        self.assertIn('data.enforceInterface(DESCRIPTOR);check(data.dataAvail()==0)',service)
        self.assertIn('check(identity.exit==0&&identity.text.trim()==pid.toString())',service)
        self.assertNotIn('listOf("sh",',service)
        self.assertIn('Shizuku.requestPermission(REQUEST)',client)
        self.assertIn('DiagnosticLogs.planJWindowBusy',client)
        self.assertIn('writeShellSnapshotLocked(context,id,"START",result)',logs)
        self.assertIn('writeShellSnapshotLocked(context,id,"END",result)',logs)

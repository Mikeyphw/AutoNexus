package io.github.mikeyphw.autonexus.autonotification

import org.junit.Assert.*
import org.junit.Test

class AnFoundationEditorModelTest {
    @Test fun exactNotifyNavigationAndFilterRosters() {
        assertEquals(78, AnEditorModel.notifySections.values.flatten().size)
        assertEquals(36, AnEditorModel.notifyNativeSections.values.flatten().size)
        AnEditorModel.notifySections.forEach { (section, keys) -> keys.forEach { assertEquals(section, AnEditorModel.section("Compose", it)) } }
        AnEditorModel.notifyNativeSections.forEach { (section, controls) -> controls.forEach { assertEquals(section, AnEditorModel.section("Compose", it.key)) } }
        assertEquals(7, AnEditorModel.filterEditors.size)
        assertEquals(54, AnEditorModel.filterEditors.values.sumOf { it.text.size })
        assertEquals(140, AnEditorModel.filterEditors.values.sumOf { it.controls.size })
    }
    @Test fun draftGroupsAreAtomicAndNullableOriginalIsDistinct() {
        val session = AnDraftSession()
        assertTrue(session.stage("title", null, "%title"))
        assertFalse(session.stageAll(listOf(AnEditorModel.Change("body", "", "new"), AnEditorModel.Change("title", "", "changed"))))
        assertEquals(listOf(AnEditorModel.Change("title", null, "%title")), session.snapshot())
        assertEquals(AnDraftSession.State.MISSING, session.state(session.snapshot().single(), emptyMap()))
        assertEquals(AnDraftSession.State.STALE, session.state(session.snapshot().single(), mapOf("title" to "")))
        session.reconcile(mapOf("title" to "%title")); assertTrue(session.snapshot().isEmpty())
        assertTrue(session.linkedReadyForNativeSave(mapOf("title" to "%title")))
        assertFalse(session.linkedReadyForNativeSave(mapOf("title" to "external")))
        assertFalse(session.clear(mapOf("title" to "%title")))
    }
    @Test fun multiFieldNativeConfirmationRetainsAllDesiredValuesUntilSave() {
        val session = AnDraftSession()
        val original = mapOf("title" to null, "body" to "old")
        assertTrue(session.stageAll(listOf(AnEditorModel.Change("title",null,"new title"),AnEditorModel.Change("body","old","new body"))))
        session.protectStagedGroup()
        val partial = original + ("title" to "new title")
        session.reconcile(partial)
        assertFalse(session.clear(partial)); assertFalse(session.discard("body"))
        assertFalse(session.stage("extra",null,"x"))
        val complete = partial + ("body" to "new body")
        session.reconcile(complete)
        assertTrue(session.linkedReadyForNativeSave(complete)); assertTrue(session.hasChanges())
        assertFalse(session.linkedReadyForNativeSave(complete + ("title" to "changed")))
        session.reconcile(original); assertTrue(session.clear(original)); assertFalse(session.hasChanges())
    }
    @Test fun restorationAndEncryptedDraftRecoveryAreFailClosed() {
        val draft=AnDraftSession();assertTrue(draft.stage("title","old","new"));draft.protectStagedGroup();draft.reconcile(mapOf("title" to "new"))
        assertTrue(draft.requestRestoration());assertFalse(draft.linkedReadyForNativeSave(mapOf("title" to "new")))
        val key=javax.crypto.spec.SecretKeySpec(ByteArray(32){it.toByte()},"AES");val token="00000000-0000-4000-8000-000000000001"
        val blob=AnDraftEnvelope.seal(key,token,"Compose",draft,1000,2000)!!
        val restored=AnDraftEnvelope.open(key,token,"Compose",blob,1001,2001)!!
        assertEquals(draft.recovery(),restored.recovery());assertTrue(restored.restoringBaseline())
        assertNull(AnDraftEnvelope.open(key,token,"Query",blob,1001,2001))
        assertNull(AnDraftEnvelope.open(key,token,"Compose",blob,1000+AnDraftEnvelope.TTL+1,2001))
        assertNull(AnDraftEnvelope.open(key,token,"Compose",blob.copyOf().apply { this[lastIndex]=(this[lastIndex].toInt() xor 1).toByte() },1001,2001))
        assertTrue(restored.restorationComplete(mapOf("title" to "old")));assertTrue(restored.clear(mapOf("title" to "old")))
    }
    @Test fun nativeGridRoundTripsAndRejectsUnsafeAmbiguity() {
        val table = AnAuthoringTools.table("a,b;c,d", ",", ";", 2)!!
        assertEquals("a,b;c,d", table.encode(table.rows))
        assertNull(table.encodeGrid(AnAuthoringTools.resizeGrid(table.rows, 0, 1)!!, 3))
        assertEquals("a,b,e;c,d,f", table.encodeGrid(listOf(listOf("a","b","e"),listOf("c","d","f")),3))
        assertNull(table.encodeGrid(listOf(listOf("a,b", "c")), 2))
        assertNull(AnAuthoringTools.table("a,b|c,d", ",", "|", 2))
        assertNull(AnAuthoringTools.table("a,b,c,", ",", "", 2))
        assertNull(AnAuthoringTools.table("%array()", ",", "", 2))
        assertNull(AnAuthoringTools.resizeGrid(listOf(listOf("a")), -1, 0))
    }
    @Test fun explicitRowSeparatorsUseNativeFirstRowOnlyWhenPresent() {
        assertEquals(2, AnAuthoringTools.table("a,b;c,d", ",", ";", null)!!.columns)
        assertEquals(2, AnAuthoringTools.table("a,b;c,d", ",", ";", 40)!!.columns)
        assertNull(AnAuthoringTools.table("a,b", ",", ";", null))
        assertNull(AnAuthoringTools.table("a,b;c", ",", ";", 2))
        assertNull(AnAuthoringTools.table("a,b,c,d", ",", "", null))
    }
    @Test fun tableCommandsFollowTextCellsAndPartialNativeConfirmationGuardsSave() {
        val table=AnAuthoringTools.table("a,b;c,d",",",";",2)!!
        val commands=table.decodeCommands("one,two;three,four")!!
        val resized=AnAuthoringTools.resizeGrid(commands,0,1)!!
        val text=listOf(listOf("a","b","e"),listOf("c","d","f"))
        assertEquals("one,two,,three,four",table.encodeCommands(resized,text))
        assertEquals(resized,AnAuthoringTools.table("a,b,e;c,d,f",",",";",2)!!.decodeCommands("one,two,,three,four"))
        assertNull(table.decodeCommands("a,b,c,d,e"))
        val session=AnDraftSession(); val base=mapOf("texts" to "a,b","commands" to "one,two","separator" to ",")
        val changes=listOf(AnEditorModel.Change("texts","a,b","a,b,c"),AnEditorModel.Change("commands","one,two","one,two,three"))
        assertTrue(session.stageLinked(changes,mapOf("separator" to ","),base))
        val partial=base+("texts" to "a,b,c");session.reconcile(partial)
        assertFalse(session.clear(partial)); assertFalse(session.discard("commands"))
        assertFalse(session.linkedReadyForNativeSave(partial));assertTrue(session.hasChanges())
        val complete=partial+("commands" to "one,two,three");session.reconcile(complete)
        assertFalse(session.linkedReadyForNativeSave(complete+("separator" to ";")));assertTrue(session.hasChanges())
        assertTrue(session.linkedReadyForNativeSave(complete));assertTrue(session.hasChanges())
        assertFalse(session.linkedReadyForNativeSave(complete+("separator" to ";")))
    }
    @Test fun priorDraftsJoinTheWholeLinkedPlan() {
        val session=AnDraftSession(); assertTrue(session.stage("style","old","new"))
        val changes=listOf(AnEditorModel.Change("texts","a,b","a,b,c"))
        val base=mapOf("texts" to "a,b","separator" to ",","style" to "old")
        assertFalse(session.stageLinked(changes,mapOf("separator" to ","),base+ ("style" to "external")))
        assertTrue(session.stageLinked(changes,mapOf("separator" to ","),base))
        val done=base+mapOf("texts" to "a,b,c","style" to "new")
        assertTrue(session.nativeControlsAllowed(done));assertFalse(session.nativeControlsAllowed(done+ ("style" to "external")))
    }
    @Test fun structuredFormRetainsRawInvalidInputAndRejectsStaleReplacement() {
        val session = AnDraftSession()
        val base = linkedMapOf("cells" to "a,b", "columns" to "2")
        val form = AnDraftSession.FormDraft(AnDraftSession.FormKind.TABLE, base, base, listOf(listOf("invalid,cell", "b", "")), 3)
        assertTrue(session.keepForm(form)); assertTrue(session.hasChanges())
        assertFalse(session.keepForm(form.copy(effective = base + ("cells" to "changed"))))
        assertFalse(session.keepForm(form.copy(rows = listOf(listOf("x".repeat(1025))))))
        assertFalse(session.keepScratch(AnEditorModel.Change("cells", "a,b", "new")))
        assertEquals("invalid,cell", session.form()!!.rows.single().first())
        session.discardForm(AnDraftSession.FormKind.RULE); assertTrue(session.hasChanges())
        session.discardForm(AnDraftSession.FormKind.TABLE); assertFalse(session.hasChanges())
    }
    @Test fun htmlAndFilterAreAdvisoryAndDoNotExecute() {
        val source = "<b>%title</b><img src='https://example.invalid'>"
        val preview = AnAuthoringTools.html(source)!!
        assertEquals(1, preview.unsupported); assertTrue(preview.markup.contains("<b>%title</b>")); assertFalse(preview.markup.contains("<img"))
        assertEquals(AnAuthoringTools.Match.REGEX_NOT_EXECUTED, AnAuthoringTools.literalFilter("(a+)+$", "a", false, false, false, true))
        assertEquals(AnAuthoringTools.ScopeOverlap.UNRESOLVED, AnAuthoringTools.scopeOverlap("%app", "Mail"))
    }
    @Test fun tableStyleIsBoundedAndPreviewOnly() {
        assertEquals(12, AnAuthoringTools.tableStyleFields.map { it.id }.toSet().size)
        assertEquals(0xff112233.toInt(), AnAuthoringTools.styleRgb("#112233"))
        assertNull(AnAuthoringTools.styleRgb("%color"))
        assertNull(AnAuthoringTools.styleSampleSize("100000"))
        assertTrue(AnAuthoringTools.styleWarnings(AnAuthoringTools.TableStyleKind.DIMENSIONS, "20,").startsWith("Not"))
        assertTrue(AnAuthoringTools.styleWarnings(AnAuthoringTools.TableStyleKind.REFERENCE, "https://example.invalid/image").contains("no file or URL"))
        val keys = (1..12).associate { "style$it" to null }
        val form = AnDraftSession.FormDraft(AnDraftSession.FormKind.TABLE_STYLE, keys, keys, listOf(List(12) { "x" }), 12)
        val session = AnDraftSession(); assertTrue(session.keepForm(form))
        assertFalse(session.keepForm(form.copy(commandRows = listOf(List(12) { "" }))))
        session.discardForm(AnDraftSession.FormKind.TABLE_STYLE); assertFalse(session.hasChanges())
    }
    @Test fun notifySectionRejectsUnknownKeysAndCrossSectionDrafts() {
        assertEquals(78,AnEditorModel.notifySections.values.flatten().toSet().size)
        val keys=linkedMapOf("config_notification_title" to null,"config_notification_text" to "body")
        val form=AnDraftSession.FormDraft(AnDraftSession.FormKind.NOTIFY_SECTION,keys,keys,listOf(listOf("title","new body")),2,scope="Content")
        val session=AnDraftSession();assertTrue(session.keepForm(form))
        assertFalse(session.keepForm(form.copy(scope="Actions")))
        assertFalse(session.keepForm(form.copy(scope=null)))
        session.discardForm(AnDraftSession.FormKind.NOTIFY_SECTION)
        assertFalse(session.keepForm(form.copy(native=mapOf("arbitrary" to "x"),effective=mapOf("arbitrary" to "x"),rows=listOf(listOf("y")),columns=1)))
    }
    @Test fun notifyImportIsStrictBoundedAndNonDestructive() {
        val header=AnEditorModel.IMPORT_HEADER
        val raw="$header\nconfig_notification_title=%title\nconfig_notification_text=line1\\nline2\\t\\\\x"
        val expected=mapOf("config_notification_title" to "%title","config_notification_text" to "line1\nline2\t\\x")
        assertEquals(expected,AnEditorModel.parseNotifyImport(raw))
        assertEquals(expected,AnEditorModel.parseNotifyImport(raw.replace("\n","\r\n")))
        assertEquals(mapOf("config_notification_title" to ""),AnEditorModel.parseNotifyImport("$header\nconfig_notification_title="))
        assertNull(AnEditorModel.parseNotifyImport("$header\nUseHTML=true"))
        assertNull(AnEditorModel.parseNotifyImport("$header\nconfig_notification_title=a\nconfig_notification_title=b"))
        assertNull(AnEditorModel.parseNotifyImport("$header\nconfig_notification_title=invalid\\q"))
        assertNull(AnEditorModel.parseNotifyImport("$header\nconfig_notification_title="+"x".repeat(8193)))
        val baseline=mapOf("config_notification_title" to null,"config_notification_text" to "old")
        val session=AnDraftSession();assertTrue(session.keepImport(raw,baseline))
        assertFalse(session.stageImport(baseline+ ("config_notification_text" to "changed")))
        assertTrue(session.snapshot().isEmpty());assertEquals(raw,session.importDraft()?.raw)
        assertFalse(session.stage("config_notification_title",null,"other"))
        assertTrue(session.stageImport(baseline));assertNull(session.importDraft())
        assertEquals(expected,session.snapshot().associate { it.key to it.draft })
        assertFalse(session.keepImport(raw,baseline))
        assertTrue(session.clear(baseline));assertFalse(session.hasChanges())
    }
    @Test fun privatePresetCatalogIsBoundedAndCanonical() {
        val raw=AnEditorModel.notifyPresets.values.first()
        val saved=AnPresetCatalog.put(AnPresetCatalog.empty,"Sample",raw,false)!!
        val bytes=AnPresetCatalog.encode(saved)!!
        assertEquals(saved,AnPresetCatalog.decode(bytes))
        assertNull(AnPresetCatalog.decode(bytes+byteArrayOf(0)))
        assertNull(AnPresetCatalog.decode(bytes.copyOf(bytes.size-1)))
        assertNull(AnPresetCatalog.put(saved,"Sample",raw,false))
        assertEquals(saved,AnPresetCatalog.put(saved,"Sample",raw,true))
        assertNull(AnPresetCatalog.put(saved,"../escape",raw,false))
        assertNull(AnPresetCatalog.put(saved,"Bad",AnEditorModel.IMPORT_HEADER+"\nUseHTML=true",false))
        assertEquals(AnPresetCatalog.empty,AnPresetCatalog.remove(saved,"Sample"))
        var full=AnPresetCatalog.empty
        repeat(AnPresetCatalog.MAX_PRESETS){full=AnPresetCatalog.put(full,"p$it",raw,false)!!}
        assertNull(AnPresetCatalog.put(full,"extra",raw,false))
        assertEquals(full,AnPresetCatalog.decode(AnPresetCatalog.encode(full)!!))
    }

    @Test fun recentNavigationIsSessionLocalAndBounded() {
        val navigation=AnDraftSession(); navigation.visitField("title"); assertTrue(navigation.toggleFavorite("title"))
        assertEquals(listOf("title"),navigation.favoriteFields()); assertTrue(navigation.snapshot().isEmpty())
    }
}

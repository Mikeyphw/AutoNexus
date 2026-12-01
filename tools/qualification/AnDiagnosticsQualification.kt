package io.github.mikeyphw.autonexus.autonotification

/** Production model behavior; Android and original editor integration remain separate. */
fun main() {
    check(AnEditorModel.families.size == 20)
    check(AnEditorModel.family(AnEditorModel.PREFIX + "Notify") == "Compose")
    check(AnEditorModel.family(AnEditorModel.PREFIX + "NotifyEvil") == null)
    check(AnEditorModel.unresolved("literal %some_var(2)"))
    check(AnEditorModel.warnings("Timeout", "%delay").single().contains("unresolved"))
    check(AnEditorModel.warnings("Timeout", "-1").isNotEmpty())
    check(AnEditorModel.warnings("BackgroundColor", "#FF4444").isEmpty())
    check(AnEditorModel.section("Compose", "ReplyAction") == "Actions")
    check(AnEditorModel.section("Compose", "NotificationChannelId") == "Delivery")
    check((1..40).all { AnEditorModel.tileNumber("com.joaomgcd.autonotification.service.ServiceTile$it") == it })
    check(AnEditorModel.tileNumber("com.joaomgcd.autonotification.service.ServiceTile01") == null)
    check(AnEditorModel.tileNumber("com.joaomgcd.autonotification.service.ServiceTile41") == null)
    val html = AnAuthoringTools.html("<b>Hello</b><img src='https://example.invalid/a'><a href='x'>url</a><font color=\"#FF4444\">Red</font>")!!
    check(html.unsupported == 3 && "<img" !in html.markup && "<a " !in html.markup && "<b>" in html.markup)
    check(AnAuthoringTools.html("x".repeat(8193)) == null)
    check(AnAuthoringTools.html("<b onclick='x'>Hi</b>")!!.unsupported == 1)
    check(AnAuthoringTools.contrast("#000000", true) == 21.0)
    check(AnAuthoringTools.contrast("#nope", false) == null)
    check(AnAuthoringTools.tableStyleFields.size == 12 && AnAuthoringTools.tableStyleFields.map { it.id }.toSet().size == 12)
    check(AnAuthoringTools.styleRgb("#112233") == 0xff112233.toInt())
    check(AnAuthoringTools.styleRgb("#00112233") == null)
    check(AnAuthoringTools.styleRgb("%color") == null)
    check(AnAuthoringTools.styleSampleSize("16") == 16f && AnAuthoringTools.styleSampleSize("100000") == null)
    check(AnAuthoringTools.styleWarnings(AnAuthoringTools.TableStyleKind.DIMENSIONS, "20,40").startsWith("Literal"))
    check(AnAuthoringTools.styleWarnings(AnAuthoringTools.TableStyleKind.DIMENSIONS, "20,").startsWith("Not"))
    check(AnAuthoringTools.styleWarnings(AnAuthoringTools.TableStyleKind.ALIGNMENT, "%alignment").contains("unresolved"))
    check(AnAuthoringTools.styleWarnings(AnAuthoringTools.TableStyleKind.REFERENCE, "https://example.invalid/image").contains("no file or URL"))
    val styleKeys = (1..12).associate { "style$it" to null }
    val styleForm = AnDraftSession.FormDraft(AnDraftSession.FormKind.TABLE_STYLE, styleKeys, styleKeys, listOf(List(12) { "x" }), 12)
    val styleDrafts = AnDraftSession()
    check(styleDrafts.keepForm(styleForm))
    check(!styleDrafts.keepForm(styleForm.copy(commandRows = listOf(List(12) { "" }))))
    check(styleDrafts.form()?.rows?.single()?.size == 12)
    styleDrafts.discardForm(AnDraftSession.FormKind.TABLE_STYLE)
    check(!styleDrafts.hasChanges())
    check(AnEditorModel.notifySections.values.flatten().size == 78 && AnEditorModel.notifySections.values.flatten().toSet().size == 78)
    val composeKeys = linkedMapOf("config_notification_title" to null, "config_notification_text" to "body")
    check(AnEditorModel.notifyNativeSections.values.flatten().size == 36)
    val importHeader = AnEditorModel.IMPORT_HEADER
    val importRaw = "$importHeader\nconfig_notification_title=literal=title\nconfig_notification_text=first\\nsecond\\t\\\\x"
    check(AnEditorModel.parseNotifyImport(importRaw) == mapOf("config_notification_title" to "literal=title", "config_notification_text" to "first\nsecond\t\\x"))
    check(AnEditorModel.parseNotifyImport("$importHeader\nconfig_notification_title=") == mapOf("config_notification_title" to ""))
    check(AnEditorModel.parseNotifyImport(importRaw.replace("\n", "\r\n")) == AnEditorModel.parseNotifyImport(importRaw))
    check(AnEditorModel.parseNotifyImport("$importHeader\nUseHTML=true") == null)
    check(AnEditorModel.parseNotifyImport("$importHeader\nconfig_notification_title=x\nconfig_notification_title=y") == null)
    check(AnEditorModel.parseNotifyImport("$importHeader\nconfig_notification_title=bad\\q") == null)
    check(AnEditorModel.parseNotifyImport("$importHeader\nconfig_notification_title=" + "x".repeat(8193)) == null)
    check(AnEditorModel.notifyPresets.values.all { AnEditorModel.parseNotifyImport(it)?.size == 2 })
    val importDraft = AnDraftSession()
    check(importDraft.keepImport(importRaw, composeKeys) && importDraft.hasChanges())
    check(!importDraft.stage("config_notification_title", null, "other"))
    check(!importDraft.stageImport(composeKeys + ("config_notification_text" to "stale")))
    check(importDraft.snapshot().isEmpty() && importDraft.importDraft()?.raw == importRaw)
    check(!importDraft.stageImport(mapOf("config_notification_title" to null)))
    check(importDraft.stageImport(composeKeys))
    check(importDraft.importDraft() == null && importDraft.snapshot().size == 2)
    check(!importDraft.keepImport(importRaw, composeKeys))
    check(importDraft.clear(composeKeys))
    check(importDraft.keepImport("malformed", composeKeys) && !importDraft.stageImport(composeKeys))
    importDraft.discardImport(); check(!importDraft.hasChanges())
    check(!importDraft.keepImport(importRaw, mapOf("unknown" to "")))
    check(!importDraft.keepImport("x".repeat(65536), composeKeys))
    val compose = AnDraftSession.FormDraft(AnDraftSession.FormKind.NOTIFY_SECTION, composeKeys, composeKeys, listOf(listOf("title","new body")), 2, scope="Content")
    check(styleDrafts.keepForm(compose))
    check(!styleDrafts.keepForm(compose.copy(scope="Actions")))
    check(!styleDrafts.keepForm(compose.copy(scope=null)))
    styleDrafts.discardForm(AnDraftSession.FormKind.NOTIFY_SECTION)
    check(!styleDrafts.keepForm(compose.copy(native=mapOf("arbitrary" to "x"),effective=mapOf("arbitrary" to "x"),rows=listOf(listOf("y")),columns=1)))
    val table = AnAuthoringTools.table("a,b,,d", ",", "", 2)!!
    check(table.rows == listOf(listOf("a","b"), listOf("","d")))
    check(table.encode(table.rows) == "a,b,,d")
    check(table.encode(listOf(listOf("a,b", "b"), listOf("", "d"))) == null)
    check(AnAuthoringTools.table("a,b,,d,", ",", "", 2) == null)
    check(AnAuthoringTools.table("a|b,c|", ",", "|", 2) == null)
    val rectangular = AnAuthoringTools.table("a,b;c,d", ",", ";", 2)!!
    check(rectangular.rectangular)
    check(AnAuthoringTools.table("a,b;c,d", ",", ";", null)?.columns == 2)
    check(AnAuthoringTools.table("a,b;c,d", ",", ";", 40)?.columns == 2)
    check(AnAuthoringTools.table("a,b", ",", ";", null) == null)
    check(AnAuthoringTools.table("a,b;c", ",", ";", 2) == null)
    check(AnAuthoringTools.table("a,b,c,d", ",", "", null) == null)
    val resized = AnAuthoringTools.resizeGrid(rectangular.rows, 0, 1)!!
    check(rectangular.encodeGrid(resized, 3) == null)
    val filled = listOf(listOf("a","b","e"), listOf("c","d","f"))
    check(rectangular.encodeGrid(filled, 3) == "a,b,e;c,d,f")
    val originalCommands = rectangular.decodeCommands("one,two;three,four")!!
    check(originalCommands == listOf(listOf("one","two"),listOf("three","four")))
    val resizedCommands = AnAuthoringTools.resizeGrid(originalCommands,0,1)!!
    check(rectangular.encodeCommands(resizedCommands,filled) == "one,two,,three,four")
    check(AnAuthoringTools.table("a,b,e;c,d,f",",",";",2)!!.decodeCommands("one,two,,three,four") == resizedCommands)
    check(rectangular.decodeCommands("a,b,c,d,e") == null)
    check(rectangular.decodeCommands("%commands()") == null)
    check(rectangular.encodeCommands(listOf(listOf("one,evil","two"),listOf("three","four")),rectangular.rows) == null)
    check(AnAuthoringTools.resizeGrid(listOf(listOf("a"), listOf("b","c")), 1, 0) == null)
    check(AnAuthoringTools.resizeGrid(listOf(listOf("a")), -1, 0) == null)
    check(rectangular.encodeGrid(listOf(listOf("x;y","z")), 2) == null)
    check(AnAuthoringTools.table("%array()", ",", "", 2) == null)
    check(AnAuthoringTools.table("a,b", ",", ",,", 2) == null)
    check(AnAuthoringTools.table("", ",", "", 3)!!.rows == listOf(listOf("","","")))
    check(AnAuthoringTools.literalFilter("hello", "HELLO", true, true, false, false) == AnAuthoringTools.Match.MATCH)
    check(AnAuthoringTools.literalFilter("hello", "HELLO", true, false, false, false) == AnAuthoringTools.Match.NO_MATCH)
    check(AnAuthoringTools.literalFilter("hello", "hello", true, false, true, false) == AnAuthoringTools.Match.NO_MATCH)
    check(AnAuthoringTools.literalFilter("(a+)+$", "a", false, false, false, true) == AnAuthoringTools.Match.REGEX_NOT_EXECUTED)
    check(AnAuthoringTools.literalFilter("[", "a", false, false, false, true) == AnAuthoringTools.Match.INVALID_REGEX)
    check(AnAuthoringTools.scopeOverlap("", "Mail") == AnAuthoringTools.ScopeOverlap.BROAD)
    check(AnAuthoringTools.scopeOverlap("mail", "Mail") == AnAuthoringTools.ScopeOverlap.SAME)
    check(AnAuthoringTools.scopeOverlap("%app", "Mail") == AnAuthoringTools.ScopeOverlap.UNRESOLVED)
    check(AnAuthoringTools.scopeOverlap(null, "Mail") == AnAuthoringTools.ScopeOverlap.UNKNOWN)
    var now = 0L
    val health = AnHealth { now }
    check(!health.authorizeRebind(true, true))
    health.connection(AnHealth.Connection.DISCONNECTED)
    check(!health.authorizeRebind(false, true)); check(!health.authorizeRebind(true, false))
    check(health.authorizeRebind(true, true)); check(!health.authorizeRebind(true, true))
    now = 60_000; check(health.authorizeRebind(true, true)); now += 60_000; check(!health.authorizeRebind(true, true))
    health.tile(40,true,2,false); health.tile(40,null,2,true); health.tile(40,false,null,false)
    check(health.snapshot().tiles.last() == AnHealth.Tile(false,null,1,now))
    health.tile(41,true,2,true); check(health.snapshot().tiles.size == 40)
    health.post(); health.remove(); health.toast(); health.match(true); health.match(false)
    check(health.snapshot().let { it.posted == 1L && it.removed == 1L && it.toasts == 1L && it.matched == 1L && it.rejected == 1L })
    val drafts = AnDraftSession()
    check(drafts.stage("title", "old", "%title"))
    check(drafts.stage("body", "old body", "new body"))
    check(drafts.snapshot().size == 2)
    check(!drafts.stage("title", "changed externally", "x"))
    check(drafts.state(drafts.snapshot().first(), mapOf("title" to "changed externally")) == AnDraftSession.State.STALE)
    check(drafts.state(drafts.snapshot().first(), emptyMap()) == AnDraftSession.State.MISSING)
    drafts.reconcile(mapOf("title" to "%title", "body" to "old body"))
    check(drafts.snapshot().single().key == "body")
    check(drafts.linkedPlan()?.changes?.size == 2)
    check(!drafts.stage("body", "old body", "old body"))
    check(!drafts.clear(mapOf("title" to "%title", "body" to "old body")))
    check(!drafts.discard("body"))
    val allConfirmed = mapOf("title" to "%title", "body" to "new body")
    val desiredBody = drafts.snapshot().single().draft
    val completeGroup = allConfirmed + ("body" to desiredBody)
    drafts.reconcile(completeGroup)
    check(drafts.linkedReadyForNativeSave(completeGroup))
    check(!drafts.linkedReadyForNativeSave(completeGroup + ("title" to "external")))
    check(!drafts.acceptConfirmedBaseline(completeGroup + ("title" to "external")))
    val continued = AnDraftSession()
    check(continued.stage("title", "old", "new")); check(!continued.acceptConfirmedBaseline(mapOf("title" to "old")))
    check(continued.acceptConfirmedBaseline(mapOf("title" to "new")) && !continued.hasChanges())
    check(continued.stage("title", "new", "next")); check(continued.snapshot().single().original == "new"); continued.protectStagedGroup(); check(continued.linkedPlan()?.changes?.single()?.original == "new")
    check(continued.transactionPlan()?.changes?.single()?.original=="old")
    continued.reconcile(mapOf("title" to "next"));check(continued.acceptConfirmedBaseline(mapOf("title" to "next")))
    check(continued.confirmedPlan()?.changes?.single()?.original=="old" && continued.confirmedPlan()?.changes?.single()?.draft=="next")
    check(!continued.stage("title","unrelated","newer"))
    val historyRecovered=AnDraftRecoveryCodec.decode(AnDraftRecoveryCodec.encode(continued)!!)!!
    check(historyRecovered.confirmedPlan()==continued.confirmedPlan())
    check(!historyRecovered.requestTransactionRestoration(mapOf("title" to "outside")))
    check(historyRecovered.requestTransactionRestoration(mapOf("title" to "next")))
    check(!historyRecovered.clear(mapOf("title" to "next")))
    check(historyRecovered.restorationComplete(mapOf("title" to "old")) && historyRecovered.clear(mapOf("title" to "old")))
    val absent=AnDraftSession();check(absent.stage("key",null,""));absent.reconcile(mapOf("key" to ""));check(absent.acceptConfirmedBaseline(mapOf("key" to "")))
    check(absent.confirmedPlan()?.changes?.single()?.original==null)
    check(absent.requestTransactionRestoration(mapOf("key" to "")) && !absent.restorationComplete(mapOf("key" to "")) && absent.restorationComplete(mapOf("key" to null)))
    val dependencies=AnDraftSession()
    check(dependencies.stageLinked(listOf(AnEditorModel.Change("text","old","new")),mapOf("separator" to ","),mapOf("text" to "old","separator" to ",")))
    check(dependencies.acceptConfirmedBaseline(mapOf("text" to "new","separator" to ",")))
    check(!dependencies.stage("separator",",",";") && dependencies.snapshot().isEmpty())
    check(dependencies.stage("text","new","later"));dependencies.protectStagedGroup()
    check(!dependencies.requestTransactionRestoration(mapOf("text" to "foreign","separator" to ",")))
    check(!dependencies.transactionPlan()!!.ready(mapOf("text" to "later","separator" to ";")))
    val legacy=AnDraftSession();check(legacy.stage("a",null,"value"))
    val v2=AnDraftRecoveryCodec.encode(legacy)!!
    val v1=v2.copyOf(v2.size-1).apply { this[3]=1 }
    check(AnDraftRecoveryCodec.decode(v1)?.recovery()==legacy.recovery())
    println("AN_R21_TRANSACTION_BASELINE_PASS")


    check(drafts.requestRestoration() && drafts.restoringBaseline())
    check(!drafts.linkedReadyForNativeSave(completeGroup) && !drafts.acceptConfirmedBaseline(completeGroup))
    check(drafts.restorationPending(completeGroup).size==2 && !drafts.restorationComplete(completeGroup))
    check(drafts.resumeConfirmation() && drafts.linkedReadyForNativeSave(completeGroup))
    check(drafts.requestRestoration())
    val sealedDraft=AnDraftRecoveryCodec.encode(drafts)!!
    val recoveredDraft=AnDraftRecoveryCodec.decode(sealedDraft)!!
    check(recoveredDraft.recovery()==drafts.recovery() && recoveredDraft.restoringBaseline())
    check(!recoveredDraft.linkedReadyForNativeSave(completeGroup))
    check(AnDraftRecoveryCodec.decode(sealedDraft+byteArrayOf(0))==null)
    check(AnDraftRecoveryCodec.decode(sealedDraft.copyOf(sealedDraft.size-1))==null)
    val token="00000000-0000-4000-8000-000000000001"
    val key=javax.crypto.spec.SecretKeySpec(ByteArray(32){it.toByte()},"AES")
    val envelope=AnDraftEnvelope.seal(key,token,"Compose",drafts,1000L,2000L)!!
    val encryptedRoundtrip=AnDraftEnvelope.open(key,token,"Compose",envelope,1001L,2001L)!!
    check(encryptedRoundtrip.recovery()==drafts.recovery())
    check(AnDraftEnvelope.open(key,token,"Table",envelope,1001L,2001L)==null)
    check(AnDraftEnvelope.open(key,"00000000-0000-4000-8000-000000000002","Compose",envelope,1001L,2001L)==null)
    check(AnDraftEnvelope.open(key,token,"Compose",envelope,1000L+AnDraftEnvelope.TTL+1,2001L)==null)
    check(AnDraftEnvelope.open(key,token,"Compose",envelope,999L,2001L)==null)
    check(AnDraftEnvelope.open(key,token,"Compose",envelope,1001L,1999L)==null)
    check(AnDraftEnvelope.open(key,token,"Compose",envelope.copyOf().apply { this[lastIndex]=(this[lastIndex].toInt() xor 1).toByte() },1001L,2001L)==null)
    check(AnDraftEnvelope.open(javax.crypto.spec.SecretKeySpec(ByteArray(32){42},"AES"),token,"Compose",envelope,1001L,2001L)==null)
    check(!envelope.contentEquals(AnDraftEnvelope.seal(key,token,"Compose",drafts,1000L,2000L)))
    val recoverScratch=AnDraftSession();check(recoverScratch.stage("title",null,""));check(recoverScratch.keepScratch(AnEditorModel.Change("body","old","new 😀")))
    check(AnDraftRecoveryCodec.decode(AnDraftRecoveryCodec.encode(recoverScratch)!!)!!.recovery()==recoverScratch.recovery())
    val recoverForm=AnDraftSession();check(recoverForm.keepForm(styleForm));check(AnDraftRecoveryCodec.decode(AnDraftRecoveryCodec.encode(recoverForm)!!)!!.recovery()==recoverForm.recovery())
    val recoverImport=AnDraftSession();check(recoverImport.keepImport(importRaw,composeKeys));check(AnDraftRecoveryCodec.decode(AnDraftRecoveryCodec.encode(recoverImport)!!)!!.recovery()==recoverImport.recovery())
    val tooLarge=AnDraftSession();check(tooLarge.stageAll((1..4).map { AnEditorModel.Change("key$it",null,"😀".repeat(4096)) }));check(AnDraftRecoveryCodec.encode(tooLarge)==null)
    val malformed=AnDraftSession();check(malformed.stage("key",null,"\uD800"));check(AnDraftRecoveryCodec.encode(malformed)==null)
    val originalGroup = drafts.linkedPlan()!!.changes.associate { it.key to it.original }
    drafts.reconcile(originalGroup); check(drafts.restorationComplete(originalGroup) && !drafts.linkedReadyForNativeSave(originalGroup)); check(drafts.clear(originalGroup) && !drafts.hasChanges() && !drafts.restoringBaseline())
    check(!drafts.stage("", "x", "y"))
    check(!drafts.stage("huge", "x", "y".repeat(8193)))
    repeat(3) { check(drafts.stage("f$it", "a".repeat(8192), "b".repeat(8192))) }
    check(!drafts.stage("overflow", "a".repeat(8192), "b".repeat(8192)))
    check(drafts.snapshot().size == 3)
    drafts.clear(); check(drafts.snapshot().isEmpty())
    check(drafts.stage("new", null, "hello"))
    check(drafts.state(drafts.snapshot().single(), mapOf("new" to null)) == AnDraftSession.State.PENDING)
    check(drafts.state(drafts.snapshot().single(), emptyMap()) == AnDraftSession.State.MISSING)
    check(!drafts.stageAll(listOf(AnEditorModel.Change("another", null, "x"), AnEditorModel.Change("new", "wrong", "y"))))
    check(drafts.snapshot().single().key == "new")
    drafts.reconcile(mapOf("new" to "hello")); check(drafts.snapshot().isEmpty())
    check(drafts.linkedReadyForNativeSave(mapOf("new" to "hello")))
    check(!drafts.linkedReadyForNativeSave(mapOf("new" to "changed")))
    check(!drafts.clear(mapOf("new" to "hello")))
    drafts.reconcile(mapOf("new" to null)); check(drafts.clear(mapOf("new" to null)))
    val base = linkedMapOf("cells" to "a,b", "columns" to "2")
    val form = AnDraftSession.FormDraft(AnDraftSession.FormKind.TABLE, base, base, listOf(listOf("invalid,cell", "b", "c")), 3)
    check(drafts.keepForm(form) && drafts.hasChanges())
    check(drafts.form()?.matches(AnDraftSession.FormKind.TABLE, base, base) == true)
    check(drafts.form()?.matches(AnDraftSession.FormKind.TABLE, base, base + ("cells" to "other")) == false)
    check(!drafts.keepForm(form.copy(effective = base + ("cells" to "other"))))
    check(!drafts.keepScratch(AnEditorModel.Change("cells", "a,b", "new")))
    check(!drafts.keepForm(form.copy(rows = listOf(listOf("x".repeat(1025))))))
    check(drafts.form()?.rows?.single()?.first() == "invalid,cell")
    drafts.discardForm(AnDraftSession.FormKind.RULE); check(drafts.hasChanges())
    drafts.discardForm(AnDraftSession.FormKind.TABLE); check(!drafts.hasChanges())
    check(drafts.keepScratch(AnEditorModel.Change("cells", "a,b", "new")))
    check(!drafts.keepForm(form)); drafts.clear(); check(!drafts.hasChanges())
    val linkedBase = mapOf("texts" to "a,b", "commands" to "one,two", "separator" to ",")
    val linkedChanges = listOf(AnEditorModel.Change("texts","a,b","a,b,c"), AnEditorModel.Change("commands","one,two","one,two,three"))
    check(drafts.stageLinked(linkedChanges,mapOf("separator" to ","),linkedBase))
    check(!drafts.discard("commands"))
    check(!drafts.stage("other",null,"unsafe"))
    val partial = linkedBase + ("texts" to "a,b,c")
    drafts.reconcile(partial); check(drafts.snapshot().single().key=="commands")
    check(!drafts.clear(partial)); check(!drafts.linkedReadyForNativeSave(partial)); check(drafts.hasChanges())
    val complete = partial + ("commands" to "one,two,three")
    drafts.reconcile(complete); check(drafts.snapshot().isEmpty() && drafts.hasChanges())
    check(!drafts.linkedReadyForNativeSave(complete + ("separator" to ";"))); check(drafts.hasChanges())
    check(drafts.linkedReadyForNativeSave(complete)); check(drafts.hasChanges())
    check(!drafts.linkedReadyForNativeSave(complete + ("separator" to ";")))
    check(!drafts.stageLinked(linkedChanges,mapOf("separator" to ","),linkedBase))
    drafts.reconcile(linkedBase); check(drafts.clear(linkedBase))
    check(drafts.stageLinked(linkedChanges,mapOf("separator" to ","),linkedBase))
    drafts.reconcile(partial); drafts.reconcile(linkedBase)
    check(drafts.snapshot().size==2 && drafts.clear(linkedBase) && !drafts.hasChanges())
    val mixed = AnDraftSession()
    check(mixed.stage("style", "old", "new"))
    check(!mixed.stageLinked(linkedChanges,mapOf("separator" to ","),linkedBase + ("style" to "external")))
    check(mixed.snapshot().single().key == "style")
    val mixedBase = linkedBase + ("style" to "old")
    check(mixed.stageLinked(linkedChanges,mapOf("separator" to ","),mixedBase))
    check(mixed.linkedPlan()?.changes?.map { it.key }?.toSet() == setOf("style", "texts", "commands"))
    val mixedComplete = complete + ("style" to "new")
    mixed.reconcile(mixedComplete); check(mixed.nativeControlsAllowed(mixedComplete))
    check(!mixed.nativeControlsAllowed(mixedComplete + ("style" to "external")))
    check(!mixed.clear(mixedComplete + ("style" to "external")))
    check(AnEditorModel.buttonTextFields.size == 21 && AnEditorModel.buttonNativeControls.size == 7)
    check(AnEditorModel.indexedActionFields.size == 15)
    val actions = AnDraftSession()
    val actionKey = AnEditorModel.indexedActionFields.first()
    val actionBase = mapOf(actionKey to "old")
    val actionForm = AnDraftSession.FormDraft(AnDraftSession.FormKind.INDEXED_ACTIONS,actionBase,actionBase,listOf(listOf("new")),1,scope="Indexed actions")
    check(actions.keepForm(actionForm))
    check(!AnDraftSession().keepForm(actionForm.copy(scope="foreign")))
    actions.navigate("Actions", 2); check(actions.navigation() == ("Actions" to 2))
    val queryTrace = AnQueryTrace()
    val queryMap = hashMapOf("antexts1" to "private")
    val queryFrame = queryTrace.enter(queryMap,true)
    queryTrace.array(queryMap,"antexts",arrayOf("private"),true)
    queryTrace.array(hashMapOf<String,String>(),"antexts",arrayOf("wrong map"),true)
    queryTrace.array(queryMap,"arbitrary",arrayOf("private"),true)
    val nestedQuery = queryTrace.enter(queryMap,false)
    queryTrace.array(queryMap,"antexts",arrayOf("wrong nested call"),true)
    check(queryTrace.leave(nestedQuery,true)==null)
    queryTrace.json("an",true)
    repeat(70) { queryTrace.array(queryMap,"animages",arrayOf("private"),true) }
    val queryRoutes = queryTrace.leave(queryFrame,true)!!
    check(queryRoutes.truncated && queryRoutes.routes.sumOf{it.successfulCalls}==64)
    check(queryRoutes.routes.single{it.route==AnQueryTrace.Route.TEXTS}.inputElements==1L)
    check("private" !in queryRoutes.toString())
    health.queryShape(queryMap,queryRoutes); check(health.snapshot().queryProvenance==queryRoutes)
    val failedQuery = queryTrace.enter(queryMap,true); queryTrace.json("an",true); check(queryTrace.leave(failedQuery,false)==null)
    val freshQuery = queryTrace.enter(queryMap,true); check(queryTrace.leave(freshQuery,true)?.routes?.isEmpty()==true)
    health.queryShape(hashMapOf("secret" to "never retain", "array" to arrayOf("hidden"), "unknown" to null))
    check(health.snapshot().query == AnHealth.QueryShape(3,1,1,1,false))
    health.queryShape(hashMapOf("anjson" to "secret json", "antexts1" to "secret text", "antexts2" to "another", "antexts0" to "invalid", "animages01" to "invalid", "animagesbig1" to "hidden", "antextsCustom" to "private", "antexts9999999999" to "invalid"))
    check(health.snapshot().query?.known == listOf(AnHealth.KnownOutput("anjson",1,1,0,0), AnHealth.KnownOutput("antexts",2,2,0,0), AnHealth.KnownOutput("animagesbig",1,1,0,0)))
    check(!health.snapshot().query.toString().contains("secret") && !health.snapshot().query.toString().contains("Custom"))
    health.queryShape(hashMapOf("secret" to "never retain", "array" to arrayOf("hidden"), "unknown" to null))
    health.queryShape((0..300).associateWith { "hidden" }.toMap()) // non-HashMap refused
    check(health.snapshot().query == AnHealth.QueryShape(3,1,1,1,false))
    val huge = HashMap<Int, String>(); repeat(301) { huge[it] = "hidden" }
    health.queryShape(huge); check(health.snapshot().query == AnHealth.QueryShape(301,256,0,0,true))
    health.filterGate(AnHealth.FilterKind.INTERCEPT,true); health.filterGate(AnHealth.FilterKind.ACTION,false)
    check(health.snapshot().filters.single { it.kind == AnHealth.FilterKind.INTERCEPT }.accepted == 1L)
    check(health.snapshot().filters.single { it.kind == AnHealth.FilterKind.ACTION }.rejected == 1L)
    health.interceptMatch(true); health.interceptMatch(false)
    check(health.snapshot().interceptMatched == 1L && health.snapshot().interceptRejected == 1L)
    val trace = AnFilterTrace(); val notification = Any(); val filter = Any()
    val frame = trace.enter(notification, filter, AnHealth.FilterKind.INTERCEPT)
    trace.mark(Any(), AnFilterTrace.Criterion.TITLE)
    val first = trace.beginComparison(notification)!!; trace.finishComparison(first, false)
    trace.mark(filter, AnFilterTrace.Criterion.TEXT)
    val next = trace.beginComparison(notification)!!
    trace.finishComparison(first, true) // stale ticket cannot consume next comparison
    trace.finishComparison(next, false)
    repeat(65) { trace.finishComparison(trace.beginComparison(notification)!!, true) }
    val r = trace.leave(frame, false)!!
    check(r.truncated && r.comparisons.sumOf { it.accepted + it.rejected } == 64)
    check(r.comparisons.single { it.criterion == AnFilterTrace.Criterion.TEXT }.rejected == 1)
    check(r.comparisons.none { it.criterion == AnFilterTrace.Criterion.TITLE })
    check(trace.beginComparison(notification) == null)
    val failed = trace.enter(notification, filter, AnHealth.FilterKind.INTERCEPT)
    check(trace.leave(failed, null) == null && trace.beginComparison(notification) == null)
    val outer = trace.enter(notification, filter, AnHealth.FilterKind.ACTION)
    val stack = (2..9).map { trace.enter(notification, filter, AnHealth.FilterKind.REPLY) }
    check(trace.beginComparison(notification) == null)
    stack.asReversed().forEach { trace.leave(it, true) }
    check(trace.leave(outer, true)?.kind == AnHealth.FilterKind.ACTION)
    val actionHealth = AnHealth { 0L }
    check(!actionHealth.snapshot().actionObserverReady && actionHealth.snapshot().actionResults.isEmpty())
    actionHealth.actionObserverReady()
    repeat(100) { actionHealth.actionResult(AnHealth.ActionBoundary.ACTION, AnHealth.ActionOutcome.SUCCESS) }
    actionHealth.actionResult(AnHealth.ActionBoundary.NAMED_REPLY, AnHealth.ActionOutcome.FAILED)
    check(actionHealth.snapshot().actionObserverReady)
    check(actionHealth.snapshot().actionResults == listOf(AnHealth.ActionResultCount(AnHealth.ActionBoundary.ACTION,AnHealth.ActionOutcome.SUCCESS,100),AnHealth.ActionResultCount(AnHealth.ActionBoundary.NAMED_REPLY,AnHealth.ActionOutcome.FAILED,1)))
    val decisive = trace.enter(notification, filter, AnHealth.FilterKind.INTERCEPT)
    trace.eventType(filter, Any(), false)
    trace.mark(filter, AnFilterTrace.Criterion.PACKAGE)
    trace.finishComparison(trace.beginComparison(notification)!!,false)
    val rejected = trace.leave(decisive,false)!!
    check(rejected.decisiveCriteria == listOf(AnFilterTrace.Criterion.PACKAGE) && !rejected.eventTypeRejected)
    val rejectedType=trace.enter(notification,filter,AnHealth.FilterKind.REPLY)
    trace.eventType(filter,notification,false)
    check(trace.leave(rejectedType,false)!!.eventTypeRejected)
    val ambiguous=trace.enter(notification,filter,AnHealth.FilterKind.ACTION)
    trace.eventType(filter,notification,false);trace.eventType(filter,notification,true)
    check(trace.leave(ambiguous,false)!!.let { it.inconsistent && !it.eventTypeRejected && it.decisiveCriteria.isEmpty() })
    val alt=trace.enter(notification,filter,AnHealth.FilterKind.INTERCEPT)
    trace.finishComparison(trace.beginComparison(notification)!!,false)
    check(trace.leave(alt,false)!!.decisiveCriteria.isEmpty())
    val gateTrace=AnFilterTrace(); val ctx=Any()
    fun observedGate(g: AnFilterTrace.Gate, accepted: Boolean = false, observe: () -> Unit) {
        val f=gateTrace.enter(notification,filter,AnHealth.FilterKind.INTERCEPT,ctx)
        observe()
        val outcome=gateTrace.leave(f,accepted)!!
        check(outcome.gates.single().gate==g)
        check(outcome.decisiveGates==if(accepted) emptyList() else listOf(g))
    }
    observedGate(AnFilterTrace.Gate.CONTEXT) { gateTrace.context(notification,Any(),true);gateTrace.context(notification,ctx,false) }
    observedGate(AnFilterTrace.Gate.ID) {
        val value=String(charArrayOf('4','2'))
        gateTrace.config(filter,AnFilterTrace.Gate.ID,value);gateTrace.nativeValue(notification,"M",41)
        gateTrace.config(filter,AnFilterTrace.Gate.ID,value);gateTrace.config(filter,AnFilterTrace.Gate.ID,value)
        gateTrace.parsed(value,0,42)
    }
    for ((g,getter,native) in listOf(Triple(AnFilterTrace.Gate.MEDIA,"t",false),Triple(AnFilterTrace.Gate.IGNORE_GROUP,"a0",true),Triple(AnFilterTrace.Gate.GROUP,"a0",false))) {
        observedGate(g) { gateTrace.config(filter,g,true);gateTrace.nativeValue(notification,getter,native) }
    }
    observedGate(AnFilterTrace.Gate.IMPORTANCE) {
        val v=String(charArrayOf('2'));gateTrace.config(filter,AnFilterTrace.Gate.IMPORTANCE,arrayListOf(3,4))
        gateTrace.nativeValue(notification,"getChannelImportance",v);gateTrace.parsed(v,null,2)
    }
    observedGate(AnFilterTrace.Gate.REPLY) { gateTrace.config(filter,AnFilterTrace.Gate.REPLY,true);gateTrace.replyApi(21,false) }
    observedGate(AnFilterTrace.Gate.APP_LIST) {
        gateTrace.config(filter,AnFilterTrace.Gate.APP_LIST,arrayListOf("private1","private2"))
        repeat(2){gateTrace.finishComparison(gateTrace.beginComparison(notification)!!,false)}
    }
    observedGate(AnFilterTrace.Gate.PRIORITY) { gateTrace.config(filter,AnFilterTrace.Gate.PRIORITY,2);gateTrace.nativeValue(notification,"S",1) }
    observedGate(AnFilterTrace.Gate.APP_LIST,true) {
        gateTrace.config(filter,AnFilterTrace.Gate.APP_LIST,arrayListOf("private1","private2"))
        gateTrace.finishComparison(gateTrace.beginComparison(notification)!!,false)
        gateTrace.finishComparison(gateTrace.beginComparison(notification)!!,true)
    }
    val changed=gateTrace.enter(notification,filter,AnHealth.FilterKind.INTERCEPT,ctx)
    val apps=arrayListOf(Any(),Any());gateTrace.config(filter,AnFilterTrace.Gate.APP_LIST,apps)
    gateTrace.finishComparison(gateTrace.beginComparison(notification)!!,false);apps[1]=Any()
    gateTrace.finishComparison(gateTrace.beginComparison(notification)!!,false)
    check(gateTrace.leave(changed,false)!!.let { it.decisiveGates.isEmpty() && it.gates.single().outcome==AnFilterTrace.Outcome.UNKNOWN })
    val incomplete=gateTrace.enter(notification,filter,AnHealth.FilterKind.INTERCEPT,ctx)
    gateTrace.config(filter,AnFilterTrace.Gate.APP_LIST,arrayListOf("private1","private2"))
    gateTrace.finishComparison(gateTrace.beginComparison(notification)!!,false)
    check(gateTrace.leave(incomplete,false)!!.let { it.decisiveGates.isEmpty() && "private" !in it.toString() })
    val both=AnHealth{0L};both.ruleObserverReady();both.ruleDecision(AnHealth.RuleBoundary.BLOCK,true)
    both.ruleDecision(AnHealth.RuleBoundary.SNOOZE,false);both.filterDetail(rejected)
    check(both.snapshot().ruleObserverReady && both.snapshot().filterDetails.single()==rejected)
    check(both.snapshot().ruleObservations.map { it.accepted to it.rejected }==listOf(1L to 0L,0L to 1L))
    val provenanceFrame=queryTrace.enter(queryMap,true)
    val getterArray=arrayOf("secret extraction value")
    queryTrace.source(AnQueryTrace.Route.TEXTS,getterArray)
    queryTrace.array(queryMap,"antexts",getterArray.copyOf(),true)
    queryTrace.source(AnQueryTrace.Route.TEXTS,getterArray)
    queryTrace.array(queryMap,"antexts",getterArray,true)
    val jsonIdentity=String(charArrayOf('x','y'));queryTrace.json("an",true,jsonIdentity)
    queryMap["anjson"]=String(charArrayOf('x','y'))
    val correlatedQuery=queryTrace.leave(provenanceFrame,true)!!
    check(correlatedQuery.routes.single { it.route==AnQueryTrace.Route.TEXTS }.sourceMatchedCalls==1)
    check(!correlatedQuery.routes.single { it.route==AnQueryTrace.Route.JSON }.outputIdentityConfirmed)
    val jsonFrame=queryTrace.enter(queryMap,true);queryTrace.json("an",true,jsonIdentity);queryMap["anjson"]=jsonIdentity
    check(queryTrace.leave(jsonFrame,true)!!.routes.single().outputIdentityConfirmed)
    val multiJson=queryTrace.enter(queryMap,true);queryTrace.json("an",true,jsonIdentity);queryTrace.json("an",true,jsonIdentity)
    check(!queryTrace.leave(multiJson,true)!!.routes.single().outputIdentityConfirmed)
    val invocation=AnActionTrace();val returned=Any()
    val namedFrame=invocation.enter(AnHealth.ActionBoundary.NAMED_REPLY)
    val registryTicket=invocation.begin(AnActionTrace.Route.REGISTRY)!!
    val nestedFrame=invocation.enter(AnHealth.ActionBoundary.DIRECT_REPLY)
    check(invocation.begin(AnActionTrace.Route.REGISTRY)==null)
    val nestedReply=invocation.begin(AnActionTrace.Route.REPLY_HELPER)!!
    invocation.finish(registryTicket,Any());invocation.finish(nestedReply,returned)
    check(invocation.leave(nestedFrame,AnHealth.ActionOutcome.SUCCESS,returned)!!.reply==AnActionTrace.Evidence.RETURNED_SAME_RESULT)
    val parentReply=invocation.begin(AnActionTrace.Route.REPLY_HELPER)!!;invocation.finish(parentReply,Any())
    invocation.finish(registryTicket,returned)
    val invocationResult=invocation.leave(namedFrame,AnHealth.ActionOutcome.SUCCESS,returned)!!
    check(invocationResult.registry==AnActionTrace.Evidence.RETURNED_SAME_RESULT && invocationResult.reply==AnActionTrace.Evidence.DIFFERENT_RESULT)
    check(invocation.begin(AnActionTrace.Route.REGISTRY)==null)
    val duplicate=invocation.enter(AnHealth.ActionBoundary.ACTION)
    val t=invocation.begin(AnActionTrace.Route.REGISTRY)!!;invocation.finish(t,returned)
    check(invocation.begin(AnActionTrace.Route.REGISTRY)==null)
    check(invocation.leave(duplicate,AnHealth.ActionOutcome.SUCCESS,returned)!!.registry==AnActionTrace.Evidence.AMBIGUOUS)
    run {
        // R18: generation, membership, one-use, ambiguity and exact dispatch identity fences.
        val selectionTrace = AnQuerySelectionTrace()
        val queryOwner = Any(); val listOwner = Any(); val chosenMember = Any(); val rejectedMember = Any()
        val selectedList = arrayListOf(chosenMember)
        fun publishSelection(now: Long) {
            val fire = selectionTrace.enter(queryOwner)
            val choose = selectionTrace.begin(listOwner, queryOwner, true, listOf(AnQuerySelectionTrace.Criterion.TITLE))!!
            selectionTrace.copied(listOwner, listOf(chosenMember,rejectedMember)) { true }
            selectionTrace.groupGate(queryOwner,rejectedMember,false)
            selectionTrace.finish(choose,selectedList) { true }
            selectionTrace.leave(fire,selectedList,true,now) { true }
        }
        publishSelection(100)
        val consumed = selectionTrace.consume(queryOwner,selectedList,101) { true }!!
        check(selectionTrace.consume(queryOwner,selectedList,102) { true } == null)
        check(selectionTrace.confirm(consumed,selectedList,true) { true }!!.let { it.complete && it.excluded == 1 && it.groupRejected == 1 })
        selectedList[0] = rejectedMember
        check(selectionTrace.confirm(consumed,selectedList,true) { true } == null)
        selectedList[0] = chosenMember
        publishSelection(200)
        check(selectionTrace.confirm(consumed,selectedList,true) { true } == null)
        check(selectionTrace.consume(queryOwner,selectedList,30_201) { true } == null)
        publishSelection(300)
        check(selectionTrace.consume(queryOwner,arrayListOf(chosenMember),301) { true } == null)
        val outerSelection = selectionTrace.enter(queryOwner)
        publishSelection(400)
        selectionTrace.leave(outerSelection,null,false,401) { true }
        check(selectionTrace.consume(queryOwner,selectedList,402) { true } == null)
        val r18Action = AnActionTrace(); val action = Any(); val originNotification = Any(); val pending = Any(); val response = Any()
        r18Action.origin(action,originNotification,AnActionTrace.OriginSlot.BUTTON_1,100)
        fun observeAction(id: String, registeredId: String, repeated: Boolean = false, throws: Boolean = false, now: Long = 101): AnActionTrace.Result {
            val frame = r18Action.enter(AnHealth.ActionBoundary.ACTION,id)
            val reg = r18Action.begin(AnActionTrace.Route.REGISTRY,registeredId)!!
            r18Action.registeredIdentity(action,registeredId)
            val selected = r18Action.selected(action,false,now)!!
            r18Action.pending(action,pending,false)
            check(r18Action.actionSend(Any()) == null)
            val sendFrame = r18Action.actionSend(pending)!!
            check(r18Action.send(Any(),null) == null)
            val send = r18Action.send(pending,null)!!
            val nestedSend = r18Action.send(pending,null)!!
            r18Action.sent(nestedSend,true); r18Action.sent(send,!throws)
            if (repeated) r18Action.sent(r18Action.send(pending,null)!!,true)
            r18Action.actionSendDone(sendFrame)
            r18Action.selectedDone(selected,response); r18Action.finish(reg,response)
            return r18Action.leave(frame,AnHealth.ActionOutcome.SUCCESS,response)!!
        }
        check(observeAction("id","id").let { it.dispatchBound && it.origin.slot == AnActionTrace.OriginSlot.BUTTON_1 })
        check(observeAction("id","other").let { !it.dispatchBound && it.identifier == AnActionTrace.Identity.DIFFERENT })
        check(observeAction("id","id",repeated=true).let { !it.dispatchBound && it.dispatch == AnActionTrace.Dispatch.AMBIGUOUS })
        check(observeAction("id","id",throws=true).let { it.dispatchBound && it.dispatch == AnActionTrace.Dispatch.THREW })
        r18Action.origin(action,Any(),AnActionTrace.OriginSlot.BUTTON_2,102)
        check(observeAction("id","id",now=103).origin.evidence == AnActionTrace.Identity.AMBIGUOUS)
        check(observeAction("id","id",now=600_101).origin.evidence == AnActionTrace.Identity.UNKNOWN)
        val mapping = AnQueryTrace()
        fun internalRoute(second: AnQueryTrace.InternalBuilder, extra: Boolean = false): AnQueryTrace.Result {
            val output = hashMapOf<String,Any>(); val list = arrayListOf("opaque")
            val frame = mapping.enter(output,true,queryOwner)
            mapping.internalBuild(queryOwner,list,AnQueryTrace.InternalBuilder.FIRST,true)
            mapping.internalBuild(queryOwner,list,second,true)
            mapping.array(output,"aninternalactions",arrayOf("opaque"),true)
            mapping.internalList(output,"aninternalactions",list,true)
            if (extra) mapping.internalBuild(queryOwner,list,second,true)
            return mapping.leave(frame,true)!!
        }
        check(internalRoute(AnQueryTrace.InternalBuilder.SECOND).internalActionListBound)
        check(!internalRoute(AnQueryTrace.InternalBuilder.FIRST).internalActionListBound)
        check(!internalRoute(AnQueryTrace.InternalBuilder.SECOND,true).internalActionListBound)
        fun observeReply(fillMatches: Boolean): AnActionTrace.Result {
            val input = Any(); val prepared = Any(); val result = Any(); val selectedReply = Any()
            val frame = r18Action.enter(AnHealth.ActionBoundary.NAMED_REPLY,"reply-id")
            val registry = r18Action.begin(AnActionTrace.Route.REGISTRY,"reply-id")!!
            r18Action.registeredIdentity(selectedReply,"reply-id")
            val selection = r18Action.selected(selectedReply,true,105)!!
            val reply = r18Action.begin(AnActionTrace.Route.REPLY_HELPER,input)!!
            r18Action.pending(input,pending,true); r18Action.prepared(prepared,true)
            r18Action.sent(r18Action.send(pending,if (fillMatches) prepared else Any())!!,true)
            r18Action.finish(reply,result); r18Action.selectedDone(selection,result); r18Action.finish(registry,result)
            return r18Action.leave(frame,AnHealth.ActionOutcome.SUCCESS,result)!!
        }
        check(observeReply(true).let { it.dispatchBound && it.remoteInput == AnActionTrace.Identity.SAME })
        check(observeReply(false).let { it.remoteInput == AnActionTrace.Identity.DIFFERENT })
        println("AN_R18_MODEL_IDENTITY_FENCES_PASS")
    }
    // R19 source-bound identity: all annotated getter shapes, both serializer paths and faults.
    run {
        val trace=AnQueryFieldTrace();val owner=Any();val member=Any();val android=Any();val roster=arrayListOf(member)
        val sel=AnQuerySelectionTrace.Consumption(roster,listOf(member),AnQuerySelectionTrace.Result(1,1,0,true,emptyList(),0,true,true),owner,1)
        fun src(o:Any):Any?=if(o===member) android else null
        val out=hashMapOf<String,Any>();val f=trace.enter(out,true,sel,::src)
        val scope=trace.begin(AnQueryFieldTrace.Route.MAP,"an",roster)!!
        val distinct=AnQueryFields.specs.distinctBy { it.variable };check(AnQueryFields.specs.size==69 && distinct.size==66)
        for(spec in distinct) {
            val descriptor=Any();val ticket=trace.readStart(descriptor,spec,spec.variable,member,android,spec.multiple)!!
            val v=String(charArrayOf('x'));val a=arrayOf(v)
            trace.readDone(ticket,descriptor,spec,spec.variable,member,android,if(spec.multiple)a else v,true)
            if(spec.multiple) { trace.joined(a,"=:=",v,true);trace.joined(a,"=:=",v,true) }
            out[spec.variable+"1"]=v;out[spec.variable]=v
        }
        trace.end(scope,out,true)
        check(trace.leave(f,true,true,::src)!!.let { it.rows.size==66 && it.rows.all { r->r.state==AnQueryFieldTrace.State.CONFIRMED && r.assignments==2 } && it.unattributedMapEntries==0 })
        val spec=AnQueryFields.byGetter.getValue("getNotificationTITLE")
        fun single(fault:String):AnQueryFieldTrace.Result? {
            val map=hashMapOf<String,Any>();val frame=trace.enter(map,true,sel,::src);val scope=trace.begin(AnQueryFieldTrace.Route.MAP,"an",roster)!!
            val d=Any();val v=String(charArrayOf('v'));val t=trace.readStart(d,spec,spec.variable,member,android,false)!!
            trace.readDone(t,d,spec,spec.variable,if(fault=="receiver")Any() else member,android,v,true)
            map["antitle1"]=if(fault=="copy")String(charArrayOf('v')) else v;map["antitle"]=v
            trace.end(scope,map,true)
            if(fault=="overwrite")trace.customWritten(map,arrayListOf("antitle"),arrayOf(v),true)
            return trace.leave(frame,true,fault!="stale") { if(fault=="source")Any() else src(it) }
        }
        check(single("receiver")!!.rows.single().state==AnQueryFieldTrace.State.UNKNOWN)
        check(single("copy")!!.rows.single().assignments==1)
        check(single("overwrite")!!.rows.single().state==AnQueryFieldTrace.State.AMBIGUOUS)
        check(single("stale")==null && single("source")==null)
        val arraySpec=AnQueryFields.byGetter.getValue("getNotificationTEXT_LINES")
        val amap=hashMapOf<String,Any>();val af=trace.enter(amap,true,sel,::src);val ascope=trace.begin(AnQueryFieldTrace.Route.MAP,"an",roster)!!
        val d=Any();val a=arrayOf(String(charArrayOf('a')));val at=trace.readStart(d,arraySpec,arraySpec.variable,member,android,true)!!
        trace.readDone(at,d,arraySpec,arraySpec.variable,member,android,a,true);a[0]="mutated";trace.joined(a,"=:=",a[0],true);amap["antextlines1"]=a[0];trace.end(ascope,amap,true)
        check(trace.leave(af,true,true,::src)!!.rows.single().state==AnQueryFieldTrace.State.AMBIGUOUS)
        val jmap=hashMapOf<String,Any>();val jf=trace.enter(jmap,true,sel,::src);val js=trace.begin(AnQueryFieldTrace.Route.JSON,"an",roster)!!;val child=trace.beginObject("an",member,android)!!
        val obj=hashMapOf<String,Any>();val v=String(charArrayOf('v'));val t=trace.readStart(d,spec,spec.variable,member,android,false)!!
        trace.readDone(t,d,spec,spec.variable,member,android,v,true);obj[spec.variable]=v;trace.jsonAssigned(obj,spec.variable,v,v,true)
        trace.jsonAssigned(obj,spec.variable,v,v,true) // unpaired duplicate, even same reference
        trace.end(child,obj,true) { _,key -> obj[key] };val json=String(charArrayOf('{','}'));trace.end(js,json,true);jmap["anjson"]=json
        check(trace.leave(jf,true,true,::src)!!.rows.single().state==AnQueryFieldTrace.State.AMBIGUOUS)
        println("AN_R19_FIELD_MODEL_FENCES_PASS")
    }
    // R20: bounded structural preview and volatile navigation/timeline.
    run {
        val parsed=AnJsonPreview.inspect("""[{"antitle":"private secret","custom-private":{"antitle":1234567,"inner-secret":[true,null]}}]""")
        check(parsed.failure==null && parsed.nodes==8) { parsed.toString() }
        check(parsed.root!!.children.single().children.map { it.label }==listOf("antitle","Member 2"))
        check(parsed.root.children.single().children[1].children.first().label=="Member 1")
        check(listOf("private secret","custom-private","inner-secret","1234567").none { it in parsed.toString() })
        for(raw in listOf("", "[1,]", "01", "1.", "true false", "{\"a\":0,\"\\u0061\":1}", "\"\\uD800\"", "\"\\uDC00\"", "\"\\z\"", "{\"x\":NaN}"))
            check(AnJsonPreview.inspect(raw).failure==AnJsonPreview.Failure.MALFORMED) { raw }
        check(AnJsonPreview.inspect("\"\\uD83D\\uDE00\"").root?.kind==AnJsonPreview.Kind.STRING)
        check(AnJsonPreview.inspect(" ".repeat(32769)).failure==AnJsonPreview.Failure.TOO_LARGE)
        check(AnJsonPreview.inspect("[".repeat(17)+"0"+"]".repeat(17)).failure==AnJsonPreview.Failure.TOO_COMPLEX)
        check(AnJsonPreview.inspect(List(512){"0"}.joinToString(",","[","]")).failure==AnJsonPreview.Failure.TOO_COMPLEX)
        var now=100L; val preview=AnQueryPreviewCapture { now }; val owner=Any();val other=Any();val editor=Any()
        check(preview.begin(owner,null,true,true)==null && preview.snapshot().state==AnQueryPreviewCapture.State.IDLE)
        fun arm(): String { val marker=preview.prepare()!!; check(!preview.arm(editor,"wrong",true) && !preview.arm(editor,marker,false));check(preview.arm(editor,marker,true) && !preview.arm(editor,marker,true));check(preview.snapshot().state==AnQueryPreviewCapture.State.WAITING_SAVE && preview.fire(owner,marker,true)==null);check(!preview.saved(other,marker,true,true));check(preview.saved(editor,marker,true,true));return marker }
        fun fire(marker:String): AnQueryPreviewCapture.Ticket { check(preview.fire(other,"wrong",true)==null);val t=preview.fire(owner,marker,true)!!;check(preview.begin(other,marker,true,true)==null);preview.fireFinished(t,owner,true);return t }
        val marker=arm();val ticket=fire(marker);check(preview.begin(owner,marker,true,true)===ticket);check(preview.stillBound(ticket,owner,marker,true))
        preview.complete(AnQueryPreviewCapture.Ticket(),"{}");check(preview.snapshot().state==AnQueryPreviewCapture.State.RUNNING)
        preview.complete(ticket,"[1]");check(preview.snapshot().shape?.nodes==2)
        preview.complete(ticket,"{}");check(preview.snapshot().shape?.nodes==2)
        now+=60000;check(preview.snapshot().let { it.state==AnQueryPreviewCapture.State.EXPIRED && it.shape==null })
        val m2=arm();val expired=fire(m2);check(preview.begin(owner,m2,true,true)===expired);preview.clear();preview.complete(expired,"{}")
        check(preview.snapshot().state==AnQueryPreviewCapture.State.IDLE)
        val m3=arm();val unavailable=fire(m3);check(preview.begin(owner,m3,true,true)===unavailable);preview.complete(unavailable,null);check(preview.snapshot().state==AnQueryPreviewCapture.State.UNAVAILABLE)
        val m4=arm();fire(m4);check(preview.fire(other,m4,true)==null && preview.snapshot().state==AnQueryPreviewCapture.State.UNAVAILABLE)
        val m5=arm();fire(m5);check(preview.begin(owner,"changed",true,true)==null && preview.snapshot().state==AnQueryPreviewCapture.State.UNAVAILABLE)
        val m6=arm();val t6=fire(m6);check(preview.begin(owner,m6,true,true)===t6 && !preview.stillBound(t6,owner,m6,false));preview.clear()
        val leaves=AnJsonPreview.boundLeaves("""{"secret":{"name":"private","count":12,"flag":true},"opaque":["x"],"unknown":null}""",mapOf("secret" to mapOf("name" to "private","count" to 12,"flag" to true),"opaque" to AnNestedExtrasTrace.Unknown))!!
        check(leaves.size==5 && leaves.count { it.confirmed }==3 && !leaves.toString().contains("private") && !leaves.toString().contains("secret"))
        check(AnJsonPreview.boundLeaves("""{"secret":1,"secret":2}""",emptyMap())==null)
        check(AnJsonPreview.boundLeaves("""{"x":2}""",mapOf("x" to 1))!!.single().confirmed==false)
        println("AN_R22_QUERY_CAPTURE_AND_LEAVES_PASS")
        val timeline=AnDiagnosticTimeline { now }; val kind=AnDiagnosticTimeline.Kind.POSTED
        timeline.record(kind);check(timeline.snapshot().events.isEmpty());timeline.enable(true)
        check(timeline.export(null)==null)
        repeat(500) { now++;timeline.record(kind) };check(timeline.snapshot().let { it.events.size==256 && it.evicted==244L })
        val exported=timeline.export(kind)!!;check(exported.startsWith("schema=autonexus.an.timeline.v1\nfilter=POSTED\ncount=256\ncapacity_evictions=244\n"))
        check(exported.lineSequence().count { it.endsWith(",POSTED") }==256 && exported.length <= 16384)
        check(timeline.export(AnDiagnosticTimeline.Kind.TOAST)==null)
        now+=900000;check(timeline.snapshot().events.isEmpty() && timeline.export(null)==null);timeline.record(kind);now--;check(timeline.snapshot().events.isEmpty())
        timeline.record(kind);timeline.enable(false);check(timeline.snapshot().let { !it.enabled && it.events.isEmpty() && it.evicted==0L })
        val draft=AnDraftSession();check(!draft.toggleFavorite("unvisited"));repeat(40) { draft.visitField("field$it") }
        check(draft.recentFields().size==32 && draft.recentFields().first()=="field39")
        check(draft.toggleFavorite("field39"));draft.visitField("field39");check(draft.recentFields().count { it=="field39" }==1)
        draft.visitField("bad\nkey");check("bad\nkey" !in draft.recentFields());check(draft.favoriteFields()==listOf("field39"))
        check(draft.toggleFavorite("field39") && draft.favoriteFields().isEmpty() && draft.snapshot().isEmpty())
        println("AN_R20_DIAGNOSTIC_MODEL_PASS")
    }
    val presetRaw = AnEditorModel.notifyPresets.values.first()
    val preset = AnPresetCatalog.put(AnPresetCatalog.empty,"Example",presetRaw,false)!!
    val encoded = AnPresetCatalog.encode(preset)!!
    check(AnPresetCatalog.decode(encoded) == preset)
    check(AnPresetCatalog.decode(encoded + byteArrayOf(1)) == null)
    check(AnPresetCatalog.decode(encoded.copyOf(encoded.size-1)) == null)
    check(AnPresetCatalog.put(preset,"Example",presetRaw,false) == null)
    check(AnPresetCatalog.put(preset,"Example",presetRaw,true) == preset)
    check(AnPresetCatalog.put(preset,"../escape",presetRaw,false) == null)
    check(AnPresetCatalog.put(preset,"bad",AnEditorModel.IMPORT_HEADER+"\nUnknown=1",false) == null)
    check(AnPresetCatalog.remove(preset,"Example") == AnPresetCatalog.empty)
    var fullPresets = AnPresetCatalog.empty
    repeat(AnPresetCatalog.MAX_PRESETS) { fullPresets = AnPresetCatalog.put(fullPresets,"p$it",presetRaw,false)!! }
    check(AnPresetCatalog.put(fullPresets,"overflow",presetRaw,false) == null)
    check(AnPresetCatalog.decode(AnPresetCatalog.encode(fullPresets)!!) == fullPresets)
    println("AN_FULL_MODEL_PASS")

}

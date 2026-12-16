import SwiftUI
import PhotosUI
import Shared

struct ChatRoute: Hashable {
    let id: String
    /// Id того, хто питає організатора; nil — загальний чат події.
    var thread: String? = nil
    /// Відкрито з деталей цієї події: корінець у шапці веде назад, а не відкриває деталі вдруге.
    var fromDetail = false
}

/// Опитування чату веде спільний шар: екран лише відкриває (.task) і закриває (.onDisappear) його.
struct ChatView: View {
    let eventID: String
    var thread: String? = nil
    var fromDetail = false
    @EnvironmentObject var model: AppModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.colorScheme) private var scheme
    @Environment(\.dynamicTypeSize) private var typeSize
    @State private var draft = ""
    @State private var reporting: ChatMessage?
    @State private var confirmingDecline = false
    @State private var copiedNumber: String?
    @State private var showingPerson = false
    @State private var blocking: ChatMessage?
    @State private var menu: MessageMenu?
    /// Скарга й блокування — окремі аркуші: їх відкриваємо, лише коли меню вже закрилось.
    @State private var afterMenu: (() -> Void)?
    @State private var held: String?
    @State private var copied = false
    @FocusState private var composing: Bool
    @State private var proofItem: PhotosPickerItem?
    @State private var preparingProof = false
    @State private var proofProblem: String?
    @State private var viewing: ProofImage?

    /// Чат відкривають і з пушу, тож подію шукаємо в усіх списках стану.
    private var event: Event? {
        guard let state = model.state else { return nil }
        // Без конкатенації: кожне читання — два Kotlin-списки через міст, а читають з кожної бульбашки.
        if let event = state.detail.event, event.id == eventID { return event }
        return state.library.myEvents.first { $0.id == eventID } ?? state.map.events.first { $0.id == eventID }
    }
    private var chat: ChatState? { model.state?.chat.flatMap { $0.eventId == eventID && $0.thread == thread ? $0 : nil } }
    private var userId: String? { model.state?.session.userId }
    private var canSendProof: Bool { model.state?.canSendPaymentProof() == true }
    private var organizer: Bool { event.flatMap { model.state?.organizes(event: $0) } ?? false }
    private var paymentStatus: PaymentStatus? { model.state?.paymentInOpenChat() }
    private var personName: String { thread.flatMap { model.state?.threadPersonName(eventId: eventID, thread: $0) } ?? Copy.chat_member }
    private var personHasWritten: Bool { chat?.messages.contains { $0.authorId == thread } == true }
    private var organizerTrust: String? {
        guard let profile = chat?.organizer else { return nil }
        var facts = [profile.name]
        if let since = memberSince(profile.memberSince) { facts.append(Copy.profile_member_since(since)) }
        if profile.organized > 0 { facts.append("\(profile.organized) \(Copy.profile_organized(Int(profile.organized)))") }
        return facts.joined(separator: " · ")
    }
    private var amount: String? { event?.gathering.flatMap(gatheringPrice) }
    private var lastProofId: String? {
        guard organizer, paymentStatus == .proofSent else { return nil }
        return chat?.messages.last { $0.image != nil && $0.authorId == thread }?.id
    }
    private var showsPaymentBar: Bool {
        guard let paymentStatus else { return false }
        return organizer || paymentStatus == .paid || chat?.messages.isEmpty == false
    }
    /// Ті самі пороги, що на сервері: тиждень після кінця; розмова про оплату — 30 днів і після скасування (OnlinePayment.kt).
    private var readOnly: Bool { event?.chatReadOnly(thread: thread != nil) ?? false }

    var body: some View {
        VStack(spacing: 0) {
            header
            if showsPaymentBar, let paymentStatus, let thread {
                PaymentRequestBar(
                    status: paymentStatus, organizer: organizer, person: personName,
                    amount: amount, enabled: model.state?.mutating != true,
                    confirm: { model.app.approveMember(eventId: eventID, userId: thread) },
                    decline: { confirmingDecline = true }
                )
            }
            content
            if readOnly { closedNote } else { composer }
        }
        .background(Palette.canvas)
        .hidesTabBar()
        .toolbar(.hidden, for: .navigationBar)
        .navigationBarBackButtonHidden()
        .task {
            if let thread { model.app.openQuestion(eventId: eventID, askerId: thread) } else { model.app.openChat(eventId: eventID) }
        }
        .onDisappear { model.app.closeChat(eventId: eventID); model.app.closePerson() }
        .personSheet(model, isPresented: $showingPerson)
        .sheet(item: $menu, onDismiss: { afterMenu?(); afterMenu = nil }) { item in
            let mine = item.message.authorId == userId
            MessageMenuSheet(
                message: item.message, mine: mine, canDelete: organizer || mine, confirming: item.deleting,
                copy: { UIPasteboard.general.string = item.message.body; menu = nil; afterMenu = showCopied },
                report: { afterMenu = { reporting = item.message }; menu = nil },
                block: { afterMenu = { blocking = item.message }; menu = nil },
                delete: { model.app.deleteMessage(messageId: item.message.id); menu = nil }
            )
        }
        .sensoryFeedback(.impact(weight: .light), trigger: menu?.id) { $1 != nil }
        .overlay(alignment: .bottom) { if copied { copiedToast } }
        .confirmationDialog(
            Copy.block_user_body_chat,
            isPresented: Binding(get: { blocking != nil }, set: { if !$0 { blocking = nil } }), titleVisibility: .visible
        ) {
            Button(Copy.block_confirm, role: .destructive) { if let message = blocking { model.app.blockUser(userId: message.authorId) } }
        }
        .onChange(of: chat?.failedDraft) { _, failed in
            guard failed != nil, let text = model.app.consumeFailedDraft() else { return }
            if draft.isEmpty { draft = text }
        }
        .confirmationDialog(Copy.decline_confirm_title, isPresented: $confirmingDecline, titleVisibility: .visible) {
            Button(Copy.decline, role: .destructive) { if let thread { model.app.declineMember(eventId: eventID, userId: thread) } }
        } message: { Text(Copy.decline_confirm_body_pay(personName)) }
        .sheet(item: $reporting) { message in
            ReportSheet(target: .message) { reason, details in
                model.app.reportMessage(messageId: message.id, reason: reason, details: details)
            }.presentationDetents([.medium, .large])
        }
        .notice(model.state?.notice?.presented) { model.app.clearNotice() }
        // JPEG без метаданих (EXIF не йде на сервер).
        .onChange(of: proofItem) { _, item in
            guard let item else { return }
            preparingProof = true
            proofProblem = nil
            Task {
                switch await pickedJPEG(item, maxPixel: CGFloat(ChatRules.shared.PROOF_SIDE)) {
                case .success(let jpeg):
                    let text = draft
                    draft = ""
                    model.app.sendPaymentProof(jpeg: jpeg, caption: text)
                case .failure(let problem):
                    proofProblem = problem.message
                }
                preparingProof = false
                proofItem = nil
            }
        }
        .fullScreenCover(item: $viewing) { proof in ProofViewer(image: proof.image) }
    }

    private var header: some View {
        HStack(spacing: 12) {
            Button { dismiss() } label: {
                PoruchIcon(glyph: PoruchIcons.chevronLeft, size: 20).foregroundStyle(Palette.ink)
                    .frame(width: 44, height: 44).background(Palette.surface, in: Circle())
            }.buttonStyle(PressableStyle()).accessibilityLabel(Copy.back)
            VStack(alignment: .leading, spacing: 3) {
                Text(titles.title).font(PoruchFont.ticket(21)).foregroundStyle(Palette.ink).lineLimit(1)
                Text(titles.subtitle).font(PoruchFont.caption.weight(.medium)).foregroundStyle(Palette.inkSecondary)
                    .lineLimit(typeSize.isAccessibilitySize ? 2 : 1).minimumScaleFactor(0.85)
            }
            .accessibilityElement(children: .combine)
            .accessibilityAddTraits(.isHeader)
            Spacer(minLength: 0)
            if let event { eventStub(event) }
        }
        .padding(.horizontal, 16).padding(.top, Space.sm).padding(.bottom, 12)
        .background(Palette.canvas)
        .overlay(alignment: .bottom) { PaperPerforation(color: Palette.hairline).padding(.horizontal, 16) }
    }

    /// Організатору в розмові з людиною назва — хто це, а подія — рядком нижче.
    private var titles: (title: String, subtitle: String) {
        let name = event?.displayTitle ?? Copy.chat_short
        if let thread {
            guard organizer else { return (name, organizerTrust ?? Copy.question_subtitle) }
            return (paymentStatus == nil && personHasWritten ? Copy.question_from(personName) : Copy.thread_with(personName), name)
        }
        guard let room = event?.gathering else { return (name, Copy.contact_label) }
        // Підтверджені + організатор.
        return (name, Copy.chat_subtitle(Copy.chat_members(Int(room.attendeeCount) + 1)))
    }

    /// Корінець події: день і час; тап — до деталей.
    private func eventStub(_ event: Event) -> some View {
        let date = parseEventDate(event.startsAt)
        let label = VStack(spacing: 0) {
            Text(date.map { formatter(zone: event.timeZone, "EEE").string(from: $0) } ?? "")
                .font(PoruchFont.ticket(11)).kerning(0.9).textCase(.uppercase)
                .foregroundStyle(Palette.paperInk)
                .padding(.top, 5).padding(.bottom, 3)
            Text(date.map { formatter(zone: event.timeZone, "HH:mm").string(from: $0) } ?? "—")
                .font(PoruchFont.figure(19)).monospacedDigit()
                .foregroundStyle(ticketStubInk(event))
                .frame(maxWidth: .infinity, maxHeight: .infinity)
                .background(ticketStub(event))
                .overlay(alignment: .top) { PaperPerforation().offset(y: -1.5) }
        }
        .frame(width: 58, height: 54)
        .background(Palette.paper)
        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
        .dynamicTypeSize(...DynamicTypeSize.xxLarge)
        return Group {
            if fromDetail {
                Button { dismiss() } label: { label }
            } else {
                NavigationLink(value: EventRoute(id: eventID)) { label }
            }
        }
        .buttonStyle(PressableStyle())
        .accessibilityLabel("\(event.displayTitle), \(eventDate(event))")
    }

    @ViewBuilder private var content: some View {
        let chat = self.chat
        if chat?.available == false {
            EmptyState(glyph: PoruchIcons.clock, title: Copy.chat_unavailable_title, message: Copy.chat_unavailable_hint)
                .frame(maxHeight: .infinity)
        } else if let chat, chat.offline && chat.messages.isEmpty {
            OfflineState(message: Copy.offline_chat_hint).frame(maxHeight: .infinity)
        } else if chat == nil || (chat!.loading && chat!.messages.isEmpty) {
            PoruchLoader().frame(maxWidth: .infinity, maxHeight: .infinity)
        } else {
            feed(chat!.messages)
        }
    }

    private func feed(_ messages: [ChatMessage]) -> some View {
        ScrollViewReader { proxy in
            ScrollView {
                LazyVStack(spacing: 0) {
                    rules
                    if messages.isEmpty {
                        let empty = emptyCopy
                        EmptyState(glyph: PoruchIcons.chat, title: empty.title, message: empty.hint, compact: true)
                            .padding(.top, Space.section)
                    }
                    ForEach(Array(messages.enumerated()), id: \.element.id) { index, message in
                        let previous = index > 0 ? messages[index - 1] : nil
                        let next = index + 1 < messages.count ? messages[index + 1] : nil
                        let newDay = previous.map { !sameDay($0.createdAt, message.createdAt) } ?? true
                        if newDay { dayLabel(message.createdAt) }
                        let first = newDay || !(previous.map { sameThread($0, message) } ?? false)
                        let last = !(next.map { sameThread(message, $0) && sameDay(message.createdAt, $0.createdAt) } ?? false)
                        bubble(message, first: first, last: last)
                            .padding(.top, first ? 14 : 3)
                            .id(message.id)
                            .transition(.asymmetric(
                                insertion: .offset(y: 18).combined(with: .scale(scale: 0.94, anchor: .bottom)).combined(with: .opacity),
                                removal: .opacity
                            ))
                    }
                    Color.clear.frame(height: 1).id("bottom")
                }
                .padding(.horizontal, 12).padding(.top, 14).padding(.bottom, 16)
                .motion(Motion.bounce(0.5), value: messages.count)
            }
            .scrollDismissesKeyboard(.interactively)
            .defaultScrollAnchor(.bottom)
            .onChange(of: messages.count) { _, _ in withMotion { proxy.scrollTo("bottom", anchor: .bottom) } }
            .onChange(of: composing) { _, focused in
                if focused { DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) { withMotion { proxy.scrollTo("bottom", anchor: .bottom) } } }
            }
        }
    }

    private var emptyCopy: (title: String, hint: String) {
        guard thread != nil else { return (Copy.chat_empty_title, Copy.chat_empty_hint) }
        if paymentStatus != nil {
            return organizer ? (Copy.pay_empty_title_org, Copy.pay_empty_hint_org) : (Copy.pay_empty_title_mine, Copy.pay_empty_hint_mine)
        }
        return organizer ? (Copy.question_empty_title_org, Copy.question_empty_hint_org) : (Copy.question_empty_title, Copy.question_empty_hint)
    }

    private var rules: some View {
        Text(thread == nil ? Copy.chat_disclaimer : organizer ? Copy.questions_section_hint : Copy.question_subtitle)
            .font(PoruchFont.caption.weight(.medium)).foregroundStyle(Palette.inkTertiary)
            .multilineTextAlignment(.center)
            .padding(.vertical, 10).padding(.horizontal, 14)
            .frame(maxWidth: .infinity)
            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
            .padding(.horizontal, 8).padding(.bottom, 6)
    }

    private func dayLabel(_ iso: String) -> some View {
        HStack(spacing: 10) {
            PaperPerforation(color: Palette.hairline)
            Text(dayTitle(iso))
                .font(PoruchFont.ticket(13)).kerning(0.8).textCase(.uppercase).foregroundStyle(Palette.inkSecondary)
                .padding(.horizontal, 10).padding(.top, 5).padding(.bottom, 4)
                .background(Palette.surface, in: Capsule())
                .fixedSize()
            PaperPerforation(color: Palette.hairline)
        }
        .padding(.horizontal, 4).padding(.top, 18).padding(.bottom, 6)
        .accessibilityElement(children: .combine)
        .accessibilityAddTraits(.isHeader)
    }

    /// Свої — праворуч чорнилом; гостю повідомлення організатора — з відтінком жанру й позначкою.
    private func bubble(_ message: ChatMessage, first: Bool, last: Bool) -> some View {
        let mine = message.authorId == userId
        let name = message.authorName.isEmpty ? Copy.chat_member : message.authorName
        let fromOrganizer = !mine && !organizer && message.authorId == event?.organizerId
        let tone = event.map { paint($0.category) } ?? Palette.surface
        let shape = BubbleShape(mine: mine, tail: last)
        return HStack(alignment: .bottom, spacing: 8) {
            if mine {
                Spacer(minLength: 56)
            } else {
                Button { showingPerson = true; model.app.openPerson(userId: message.authorId) } label: {
                    InitialAvatar(name: name, id: message.authorId, url: message.avatarUrl, size: 32)
                }
                .buttonStyle(.plain).accessibilityLabel(Copy.person_open("\(name)"))
                .opacity(last ? 1 : 0).disabled(!last)
            }
            VStack(alignment: mine ? .trailing : .leading, spacing: 0) {
                if first && !mine && thread == nil {
                    HStack(spacing: 6) {
                        Text(name).font(PoruchFont.ticket(15)).foregroundStyle(Palette.inkSecondary).lineLimit(1)
                        if fromOrganizer, let event {
                            Text(Copy.organizer_short)
                                .font(PoruchFont.ticket(11)).kerning(0.66).textCase(.uppercase)
                                .foregroundStyle(paintInk(event.category))
                                .padding(.horizontal, 6).padding(.top, 3).padding(.bottom, 2)
                                .background(tone, in: RoundedRectangle(cornerRadius: 5, style: .continuous))
                        }
                    }
                    .padding(.leading, 4).padding(.bottom, 4)
                }
                messageBody(message, mine: mine)
                    .padding(.horizontal, 13).padding(.vertical, 10)
                    .background {
                        if mine { shape.fill(Palette.ink) }
                        else { shape.fill(Palette.surface).overlay { if fromOrganizer { shape.fill(tone.opacity(0.3)) } } }
                    }
                    .overlay { if scheme == .dark && !mine && !fromOrganizer { shape.strokeBorder(Palette.hairline, lineWidth: 1) } }
                    .scaleEffect(held == message.id ? 0.96 : 1)
                    .motion(Motion.quick, value: held == message.id)
                    // Порожній тап: без нього довге натискання забирає прокрутку стрічки.
                    .onTapGesture {}
                    .onLongPressGesture(minimumDuration: 0.45) {
                        held = nil
                        menu = MessageMenu(message: message)
                    } onPressingChanged: { pressing in
                        held = pressing ? message.id : nil
                    }
                if last {
                    Text(clock(message.createdAt)).font(.caption.weight(.medium)).foregroundStyle(Palette.inkTertiary)
                        .padding(.horizontal, 6).padding(.top, 4)
                }
            }
            // Пріоритет — щоб відступ забрав решту ширини, а не половину.
            .frame(maxWidth: 272, alignment: mine ? .trailing : .leading)
            .layoutPriority(1)
            if !mine { Spacer(minLength: 40) }
        }
        .frame(maxWidth: .infinity, alignment: mine ? .trailing : .leading)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("\(mine ? Copy.you : name), \(clock(message.createdAt)): \(message.body)")
        // VoiceOver не робить довгого натискання: ті самі дії — через ротор.
        .accessibilityActions {
            if message.id == lastProofId, let thread { Button(Copy.approve_paid) { model.app.approveMember(eventId: eventID, userId: thread) } }
            if message.paymentDetails && !mine && !organizer, let number = ChatRules.shared.paymentNumber(text: message.body) {
                Button(Copy.copy_number) { copy(number) }
            }
            Button(Copy.chat_copy) { UIPasteboard.general.string = message.body; showCopied() }
            if !mine {
                Button(Copy.chat_report) { reporting = message }
                Button(Copy.chat_block) { blocking = message }
            }
            if organizer || mine { Button(Copy.chat_delete) { menu = MessageMenu(message: message, deleting: true) } }
        }
    }

    private func messageBody(_ message: ChatMessage, mine: Bool) -> some View {
        VStack(alignment: .leading, spacing: 3) {
            if let path = message.image {
                ProofThumb(bytes: chat?.proofs[path], missing: chat?.missingProofs.contains(path) == true, mine: mine) { image in
                    viewing = ProofImage(id: path, image: image)
                }
            }
            if message.id == lastProofId { proofDecision }
            Text(message.body).font(PoruchFont.bodyText.weight(.medium)).foregroundStyle(mine ? Palette.onBrand : Palette.ink)
                .fixedSize(horizontal: false, vertical: true)
            if message.paymentDetails && !mine && !organizer {
                VStack(alignment: .leading, spacing: Space.xs) {
                    if let number = ChatRules.shared.paymentNumber(text: message.body) {
                        ViewThatFits(in: .horizontal) {
                            HStack(spacing: Space.sm) { paymentNumber(number).fixedSize(); Spacer(minLength: 0); copyButton(number) }
                            VStack(alignment: .leading, spacing: 0) { paymentNumber(number).padding(.top, Space.sm); copyButton(number) }
                        }
                        .padding(.horizontal, 10)
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: 10, style: .continuous))
                    }
                    Text(Copy.payment_warning).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                        .fixedSize(horizontal: false, vertical: true)
                    Button { reporting = message } label: { Text(Copy.pay_report).font(PoruchFont.caption.weight(.semibold)).tapTarget() }
                        .buttonStyle(.plain).foregroundStyle(Palette.ink)
                }
                .padding(.top, Space.xs)
            }
        }
    }

    private var proofDecision: some View {
        VStack(alignment: .leading, spacing: Space.xs) {
            if let amount { Text(Copy.pay_expected(amount)).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary) }
            Button { if let thread { model.app.approveMember(eventId: eventID, userId: thread) } } label: {
                Text(Copy.approve_paid).font(PoruchFont.button).foregroundStyle(Palette.onBrand).lineLimit(1).fixedSize()
                    .padding(.horizontal, Space.lg).frame(minHeight: 40)
                    .background(Palette.brand, in: buttonShape)
                    .tapTarget()
            }
            .buttonStyle(PressableStyle())
            .disabled(model.state?.mutating == true)
        }
        .padding(.vertical, Space.xs)
    }

    private func paymentNumber(_ number: String) -> some View {
        Text(number).font(PoruchFont.bodyText.monospacedDigit().weight(.semibold)).foregroundStyle(Palette.ink).textSelection(.enabled)
    }

    private func copyButton(_ number: String) -> some View {
        Button { copy(number) } label: {
            Text(copiedNumber == number ? Copy.chat_copied : Copy.chat_copy)
                .font(PoruchFont.caption.weight(.semibold)).foregroundStyle(Palette.ink).fixedSize().tapTarget()
        }.buttonStyle(.plain).accessibilityLabel(Copy.copy_number)
    }

    /// Без пробілів: не всі банківські застосунки приймають номер групами.
    private func copy(_ number: String) {
        UIPasteboard.general.string = number.replacingOccurrences(of: " ", with: "")
        copiedNumber = number
        DispatchQueue.main.asyncAfter(deadline: .now() + 2) { if copiedNumber == number { copiedNumber = nil } }
    }

    private var closedNote: some View {
        Text(Copy.chat_read_only)
            .font(PoruchFont.subhead.weight(.medium)).foregroundStyle(Palette.inkSecondary)
            .multilineTextAlignment(.center)
            .frame(maxWidth: .infinity).padding(.horizontal, 20).padding(.vertical, 16)
            .background(Palette.surface)
    }

    private var composer: some View {
        let sending = chat?.sending == true
        let canSend = ChatRules.shared.isBody(text: draft) && !sending
        let lit = canSend || sending
        let placeholder = thread == nil ? Copy.chat_placeholder : organizer ? Copy.question_reply_placeholder : Copy.question_placeholder
        return VStack(alignment: .leading, spacing: Space.sm) {
            if let saved = model.state?.repeatablePaymentDetails(), draft.isEmpty {
                Button { draft = saved; composing = true } label: {
                    Label(Copy.pay_details_again, systemImage: "arrow.uturn.down")
                        .font(PoruchFont.caption.weight(.semibold)).foregroundStyle(Palette.ink)
                        .padding(.horizontal, Space.md).frame(minHeight: 36)
                        .background(Palette.surface, in: Capsule())
                        .tapTarget()
                }.buttonStyle(.plain)
            }
            if canSendProof {
                Text(proofProblem ?? Copy.proof_hint).font(PoruchFont.caption)
                    .foregroundStyle(proofProblem == nil ? Palette.inkSecondary : Palette.danger)
                    .fixedSize(horizontal: false, vertical: true)
            }
            HStack(alignment: .bottom, spacing: 10) {
                if canSendProof {
                    PhotosPicker(selection: $proofItem, matching: .images) {
                        Group {
                            if preparingProof { ProgressView().tint(Palette.ink) }
                            else { PoruchIcon(glyph: PoruchIcons.plus, size: 20) }
                        }
                        .foregroundStyle(Palette.ink).frame(width: 46, height: 46)
                        .background(Palette.surface, in: Circle())
                    }
                    .disabled(sending || preparingProof)
                    .accessibilityLabel(Copy.proof_attach)
                }
                TextField(placeholder, text: $draft, prompt: Text(placeholder).foregroundStyle(Palette.inkTertiary), axis: .vertical)
                    .lineLimit(1...5)
                    .focused($composing)
                    .font(PoruchFont.bodyText.weight(.medium)).foregroundStyle(Palette.ink).tint(Palette.ink)
                    .padding(.horizontal, 16).padding(.vertical, 12)
                    .frame(minHeight: 46)
                    .background(Palette.surface, in: RoundedRectangle(cornerRadius: 23, style: .continuous))
                    .overlay {
                        if scheme == .dark { RoundedRectangle(cornerRadius: 23, style: .continuous).strokeBorder(Palette.hairline, lineWidth: 1) }
                    }
                Button {
                    let text = draft
                    draft = ""
                    model.app.sendMessage(text: text)
                } label: {
                    Group {
                        if sending { ProgressView().tint(sendInk) }
                        else { PoruchIcon(glyph: PoruchIcons.arrowUp, size: 22) }
                    }
                    .foregroundStyle(lit ? sendInk : Palette.inkTertiary).frame(width: 46, height: 46)
                    .background(lit ? sendTone : Palette.surface, in: Circle())
                }
                .buttonStyle(PressableStyle())
                .disabled(!canSend)
                .motion(value: lit)
                .accessibilityLabel(Copy.rate_send)
            }
        }
        .padding(.horizontal, 12).padding(.top, 10).padding(.bottom, Space.sm)
        .background(Palette.canvas)
        .overlay(alignment: .top) { Rectangle().fill(Palette.hairline).frame(height: 1) }
    }

    private var sendTone: Color { event.map { ticketStub($0) } ?? Palette.ink }
    private var sendInk: Color { event.map { ticketStubInk($0) } ?? Palette.onBrand }

    private var copiedToast: some View {
        Text(Copy.chat_copied)
            .font(PoruchFont.bodyText.weight(.semibold)).foregroundStyle(Palette.onBrand)
            .padding(.horizontal, 16).padding(.vertical, 12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.ink, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
            .shadow(color: .black.opacity(0.3), radius: 12, y: 10)
            .padding(.horizontal, 24).padding(.bottom, 104)
            .transition(.move(edge: .bottom).combined(with: .opacity))
            .accessibilityHidden(true)
    }

    private func showCopied() {
        AccessibilityNotification.Announcement(Copy.chat_copied).post()
        withMotion { copied = true }
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.8) { withMotion { copied = false } }
    }
}

private struct PaymentRequestBar: View {
    let status: PaymentStatus
    let organizer: Bool
    let person: String
    let amount: String?
    let enabled: Bool
    let confirm: () -> Void
    let decline: () -> Void

    private var awaiting: Bool { status != .paid && status != .cancelled }

    var body: some View {
        VStack(alignment: .leading, spacing: Space.sm) {
            HStack(alignment: .firstTextBaseline, spacing: Space.md) {
                Text(text).font(PoruchFont.subhead).foregroundStyle(Palette.ink).fixedSize(horizontal: false, vertical: true)
                    .frame(maxWidth: .infinity, alignment: .leading)
                if let amount { Text(amount).font(PoruchFont.cardName).foregroundStyle(Palette.ink).fixedSize() }
            }
            if organizer && awaiting {
                // Великий шрифт: кнопки стають одна під одну, а не вилазять за край.
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: Space.md) { Spacer(minLength: 0); declineButton; if status != .proofSent { confirmButton } }
                    VStack(alignment: .trailing, spacing: Space.sm) { if status != .proofSent { confirmButton }; declineButton }
                        .frame(maxWidth: .infinity, alignment: .trailing)
                }
                .disabled(!enabled)
            }
        }
        .padding(.horizontal, Space.page).padding(.vertical, Space.md)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(awaiting ? Palette.accentContainer : Palette.surfaceMuted)
        .accessibilityElement(children: .contain)
    }

    private var declineButton: some View {
        Button(action: decline) {
            Text(Copy.decline).font(PoruchFont.button).foregroundStyle(Palette.inkSecondary).lineLimit(1).fixedSize()
                .tapTarget()
        }.buttonStyle(.plain)
    }

    private var confirmButton: some View {
        Button(action: confirm) {
            Text(Copy.approve_paid).font(PoruchFont.button).foregroundStyle(Palette.onBrand).lineLimit(1).fixedSize()
                .padding(.horizontal, Space.lg).frame(minHeight: 40)
                .background(Palette.brand, in: buttonShape)
                .tapTarget()
        }.buttonStyle(PressableStyle())
    }

    private var text: String {
        switch status {
        case .waitingForDetails: organizer ? Copy.pay_thread_details_org(person) : Copy.pay_thread_details_mine
        case .waitingForPayment: organizer ? Copy.pay_thread_waiting_org(person) : Copy.pay_thread_waiting_mine
        case .proofSent: organizer ? Copy.pay_thread_proof_org(person) : Copy.pay_thread_proof_mine
        case .cancelled: organizer ? Copy.pay_thread_cancelled_org : Copy.pay_thread_cancelled_mine
        default: organizer ? Copy.pay_thread_paid_org(person) : Copy.pay_thread_paid_mine
        }
    }
}

struct ProofImage: Identifiable {
    let id: String
    let image: UIImage
}

/// Байти зі спільного шару (`ChatState.proofs`) зменшуємо поза головним потоком.
private struct ProofThumb: View {
    let bytes: KotlinByteArray?
    let missing: Bool
    let mine: Bool
    let open: (UIImage) -> Void
    @State private var image: UIImage?
    @State private var broken = false

    var body: some View {
        Group {
            if let image {
                Button { open(image) } label: {
                    Image(uiImage: image).resizable().scaledToFill()
                        .frame(maxWidth: 240, maxHeight: 320)
                        .clipShape(RoundedRectangle(cornerRadius: 12, style: .continuous))
                }
                .buttonStyle(.plain)
                .accessibilityLabel(Copy.proof_open)
            } else if missing || broken {
                Text(Copy.proof_unavailable).font(PoruchFont.caption)
                    .foregroundStyle(mine ? Palette.onBrand.opacity(0.75) : Palette.inkSecondary)
            } else {
                RoundedRectangle(cornerRadius: 12, style: .continuous).fill(Palette.surfaceMuted)
                    .frame(width: 160, height: 120)
                    .overlay { ProgressView() }
            }
        }
        .task(id: bytes != nil) {
            guard image == nil, let bytes else { return }
            let data = swiftData(bytes)
            let decoded = await Task.detached(priority: .userInitiated) { ThumbnailCache.downsample(data, to: 1600) }.value
            if let decoded { image = decoded } else { broken = true }
        }
    }
}

private struct ProofViewer: View {
    let image: UIImage
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        ZStack(alignment: .topTrailing) {
            Color.black.ignoresSafeArea()
            Image(uiImage: image).resizable().scaledToFit().frame(maxWidth: .infinity, maxHeight: .infinity)
                .accessibilityLabel(Copy.proof_open)
            IconPill(glyph: PoruchIcons.close, label: Copy.close, size: 40) { dismiss() }.padding(Space.page)
        }
        .onTapGesture { dismiss() }
    }
}

/// Хвостик — на останньому повідомленні групи.
private struct BubbleShape: InsettableShape {
    let mine: Bool
    let tail: Bool
    var inset: CGFloat = 0

    func inset(by amount: CGFloat) -> BubbleShape { var copy = self; copy.inset += amount; return copy }

    func path(in rect: CGRect) -> Path {
        let r = rect.insetBy(dx: inset, dy: inset)
        let big: CGFloat = 18, small: CGFloat = tail ? 6 : 18
        let radii = RectangleCornerRadii(
            topLeading: big, bottomLeading: mine ? big : small,
            bottomTrailing: mine ? small : big, topTrailing: big
        )
        return UnevenRoundedRectangle(cornerRadii: radii, style: .continuous).path(in: r)
    }
}

private func plural(_ n: Int, _ one: String, _ few: String, _ many: String) -> String {
    let mod10 = n % 10, mod100 = n % 100
    if mod10 == 1 && mod100 != 11 { return one }
    if (2...4).contains(mod10) && !(12...14).contains(mod100) { return few }
    return many
}

private let clockFormatter: DateFormatter = {
    let formatter = DateFormatter()
    formatter.locale = Locale(identifier: "uk_UA")
    formatter.dateFormat = "HH:mm"
    return formatter
}()

private let dayFormatter: DateFormatter = {
    let formatter = DateFormatter()
    formatter.locale = Locale(identifier: "uk_UA")
    formatter.dateFormat = "d MMMM"
    return formatter
}()

private func clock(_ iso: String) -> String {
    parseEventDate(iso).map { clockFormatter.string(from: $0) } ?? ""
}

private func dayTitle(_ iso: String) -> String {
    guard let date = parseEventDate(iso) else { return "" }
    let calendar = Calendar.current
    if calendar.isDateInToday(date) { return Copy.chat_today }
    if calendar.isDateInYesterday(date) { return Copy.chat_yesterday }
    return dayFormatter.string(from: date)
}

private func sameDay(_ a: String, _ b: String) -> Bool {
    guard let first = parseEventDate(a), let second = parseEventDate(b) else { return false }
    return Calendar.current.isDate(first, inSameDayAs: second)
}

private func sameThread(_ previous: ChatMessage, _ next: ChatMessage) -> Bool {
    guard previous.authorId == next.authorId,
          let first = parseEventDate(previous.createdAt), let second = parseEventDate(next.createdAt) else { return false }
    return second.timeIntervalSince(first) < 5 * 60
}

/// `sheet(item:)` потребує identity: у Kotlin-класу вона є, лише не оголошена.
extension ChatMessage: @retroactive Identifiable {}

struct MessageMenu: Identifiable {
    let message: ChatMessage
    var deleting = false
    var id: String { message.id }
}

/// Довге натискання: текст повідомлення й дії; видалення підтверджуємо тут же.
private struct MessageMenuSheet: View {
    let message: ChatMessage
    let mine: Bool
    let canDelete: Bool
    @State var confirming: Bool
    let copy: () -> Void
    let report: () -> Void
    let block: () -> Void
    let delete: () -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var height: CGFloat = 320

    var body: some View {
        Group {
            if confirming { confirm } else { actions }
        }
        .padding(.horizontal, 16).padding(.top, 22).padding(.bottom, Space.lg)
        .frame(maxWidth: .infinity, alignment: .leading)
        .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationBackground(Palette.surfaceRaised)
    }

    private var actions: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text(message.body)
                .font(PoruchFont.subhead.weight(.medium)).foregroundStyle(Palette.inkSecondary).lineLimit(4)
                .padding(.horizontal, 14).padding(.vertical, 12)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(Palette.surface, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                .padding(.horizontal, 4)
            VStack(spacing: 0) {
                row(Copy.chat_copy, divider: false, action: copy)
                if !mine {
                    row(Copy.chat_report, action: report)
                    row(Copy.chat_block, action: block)
                }
                if canDelete { row(Copy.chat_delete, danger: true) { withMotion { confirming = true } } }
            }
            .background(Palette.surface, in: RoundedRectangle(cornerRadius: 16, style: .continuous))
        }
    }

    private func row(_ title: String, danger: Bool = false, divider: Bool = true, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title).font(PoruchFont.ticket(19)).foregroundStyle(danger ? Palette.danger : Palette.ink)
                .padding(.horizontal, 18)
                .frame(maxWidth: .infinity, minHeight: 54, alignment: .leading)
                .contentShape(Rectangle())
        }
        .buttonStyle(PressableStyle())
        .overlay(alignment: .top) { if divider { Rectangle().fill(Palette.hairline).frame(height: 1) } }
    }

    private var confirm: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(Copy.chat_delete_title).font(PoruchFont.ticket(28)).foregroundStyle(Palette.ink)
                .padding(.horizontal, 4).accessibilityAddTraits(.isHeader)
            Text(Copy.chat_delete_body).font(PoruchFont.bodyText.weight(.medium)).foregroundStyle(Palette.inkSecondary)
                .padding(.horizontal, 4).padding(.top, 10)
            VStack(spacing: 10) {
                Button(action: delete) {
                    Text(Copy.chat_delete).font(PoruchFont.ticket(19)).foregroundStyle(Palette.paper)
                        .frame(maxWidth: .infinity, minHeight: 52)
                        .background(Palette.dangerFill, in: RoundedRectangle(cornerRadius: 14, style: .continuous))
                }
                Button { dismiss() } label: {
                    Text(Copy.chat_delete_keep).font(PoruchFont.ticket(18)).foregroundStyle(Palette.ink)
                        .frame(maxWidth: .infinity, minHeight: 48)
                        .contentShape(Rectangle())
                }
            }
            .buttonStyle(PressableStyle())
            .padding(.top, 20)
        }
    }
}

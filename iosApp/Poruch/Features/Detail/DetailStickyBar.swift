import SwiftUI
import Shared

extension EventDetailView {
    /// Корінець-панель з превʼю: кремовий друк, пунктир відриву вгорі, без бічного корінця.
    func stickyBar(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            if orgView(view) {
                orgBar(event, view)
            } else if view.canWantCompany || view.canSeekCompany {
                // На великому шрифті — одне під одним: кнопка з fixedSize розпирала панель ширше за екран.
                if typeSize.isAccessibilitySize {
                    summary(view)
                    if view.action != .none { secondaryAction(event, view) }
                } else {
                    HStack(spacing: Space.md) {
                        summary(view)
                        Spacer(minLength: 0)
                        if view.action != .none { secondaryAction(event, view).fixedSize(horizontal: true, vertical: false) }
                    }
                }
            } else {
                let layout = typeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.md)) : AnyLayout(HStackLayout(spacing: Space.md))
                layout {
                    summary(view).frame(maxWidth: .infinity, alignment: .leading)
                    HStack(spacing: Space.md) {
                        if view.hasChat, view.action == .leave || view.action == .organizer {
                            NavigationLink(value: ChatRoute(id: event.id, fromDetail: true)) {
                                PoruchIcon(glyph: PoruchIcons.chat, size: 22).foregroundStyle(Palette.ink)
                                    .frame(width: 52, height: 52)
                                    .background(Palette.canvas, in: RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
                                    .overlay(RoundedRectangle(cornerRadius: Corner.md, style: .continuous).strokeBorder(Palette.hairline, lineWidth: 1))
                            }
                            .buttonStyle(PressableStyle())
                            .accessibilityLabel(Copy.contact_label)
                        }
                        if view.action != .none { primaryAction(event, view) }
                    }
                }
            }
            if view.canWantCompany && view.companyTeaser?.mine == true {
                companySearchingRow(view)
            } else if view.canWantCompany {
                // На великому шрифті без гліфа: поруч із корінцем напис обрізався.
                OutlineButton(title: Copy.company_want, glyph: typeSize.isAccessibilitySize ? nil : PoruchIcons.social, enabled: !view.mutating) {
                    // Гостя спільний шар веде на вхід і ставить намір після нього.
                    model.app.wantCompany()
                    companyAsked = true
                    if !view.signedIn { auth = .company }
                }
                .coachTarget(.companion)
            }
        }
        // Б'є лише щойно зроблений запис, а не стан, з яким екран відкрили.
        .onChange(of: participationStamp(view)?.0) { _, stamp in
            guard stamp != nil, joinTapped else { return }
            joinTapped = false
            stampHit += 1
        }
        .padding(.top, 20).padding(.bottom, 16).padding(.leading, 18).padding(.trailing, 14)
        .background(Palette.surfaceRaised, in: RoundedRectangle(cornerRadius: 24, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: 24, style: .continuous).strokeBorder(Palette.edge, lineWidth: 1)
        }
        .overlay(alignment: .top) { PaperPerforation(color: Palette.hairline).padding(.horizontal, 22).padding(.top, 6) }
        .floating(radius: 15)
        .padding(.horizontal, 10)
        .confirmationDialog(Copy.leave, isPresented: $confirmingLeave, titleVisibility: .hidden) {
            Button(Copy.leave, role: .destructive) { _ = actions.perform(.leave, on: event, signedIn: view.signedIn) }
        }
    }

    @ViewBuilder func primaryAction(_ event: Event, _ view: DetailScreenState) -> some View {
        if view.opensPaymentChat, let me = view.userId {
            SecondaryButton(title: Copy.pay_chat_open, glyph: PoruchIcons.chat, lines: 3) { writingTo = ChatRoute(id: event.id, thread: me) }
                .frame(maxWidth: .infinity)
                .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        } else if sharesOnPanel(view) {
            if view.shareMode == .promote {
                PrimaryButton(
                    title: Copy.share_promote, glyph: PoruchIcons.share,
                    loading: threadsEvent != nil, enabled: screen.detailsLoaded && threadsEvent == nil
                ) { threadsEvent = event }
            } else {
                // «Лише за посиланням»: особисте посилання другу, як на Android.
                PrimaryButton(title: Copy.share_friend, glyph: PoruchIcons.personAdd, loading: inviting) { invite(event) }
            }
        } else if view.action == .leave {
            GoButton(going: true, loading: view.mutating) { confirmingLeave = true }
        } else if view.action == .join {
            GoButton(going: false, loading: view.mutating, enabled: !view.mutating) {
                if actions.perform(view.action, on: event, signedIn: view.signedIn) { joinTapped = true } else { auth = .join }
            }
        } else if participationStamp(view) != nil {
            SecondaryButton(title: view.action.title, enabled: view.action.isEnabled && !view.mutating, lines: 3) {
                if !actions.perform(view.action, on: event, signedIn: view.signedIn) { auth = .join }
            }
            .frame(maxWidth: .infinity)
            // На AX3 напис поруч із корінцем обрізався; до AX1 вміщається в три рядки.
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        } else {
            PrimaryButton(title: view.action.title, loading: view.mutating, enabled: view.action.isEnabled && !view.mutating) {
                let joining = view.action == .join || view.action == .request || view.action == .joinWaitlist
                // Прапорець — лише коли запит справді пішов: штамп після входу гостя — не його дотик.
                if view.payOnline && view.action == .request && view.signedIn { payTermsFor = PayTermsTarget(event: event); return }
                if actions.perform(view.action, on: event, signedIn: view.signedIn) {
                    joinTapped = joining
                    if view.payOnline && view.action == .request, let me = view.userId { writingTo = ChatRoute(id: event.id, thread: me) }
                } else { auth = .join }
            }
        }
    }

    func sharesOnPanel(_ view: DetailScreenState) -> Bool {
        view.action == .organizer && view.canInvite
    }

    func participationStamp(_ view: DetailScreenState) -> (String, BadgeTone, PoruchGlyph?)? {
        switch view.action {
        case .leave: (Copy.going, .success, PoruchIcons.check)
        case .requested: (view.payOnline ? Copy.stamp_pay : Copy.stamp_request, .accent, nil)
        case .leaveWaitlist: (Copy.stamp_waitlist, .accent, nil)
        default: nil
        }
    }

    private func summary(_ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            if let title = barTitle(view) {
                Text(title).font(PoruchFont.ticket(22, .title3)).foregroundStyle(Palette.ink).lineLimit(1).minimumScaleFactor(0.8)
            }
            if view.listing == nil { subline(view) }
        }
        .fixedSize(horizontal: false, vertical: true)
    }

    private func subline(_ view: DetailScreenState) -> some View {
        Text([view.room.flatMap { $0.price != nil && !view.ended && !view.cancelled ? payWhenText($0) : nil }, view.seatsSummary]
                .compactMap { $0 }.joined(separator: " · ")).font(PoruchFont.subhead)
                .foregroundStyle(view.event?.isCalledOff == true ? Palette.danger : Palette.inkSecondary)
                .lineLimit(3)
    }

    /// Афіша: ціна чи стан джерела голосом квитка; зустріч: «Місце ваше», ціна або «Безкоштовно».
    func barTitle(_ view: DetailScreenState) -> String? {
        if view.listing != nil { return view.seatsSummary }
        guard let room = view.room, !view.ended, !view.cancelled else { return view.room.flatMap(gatheringPrice) }
        if room.joined && !view.organizer { return Copy.detail_bar_yours }
        return gatheringPrice(room) ?? Copy.listing_free
    }

    func secondaryAction(_ event: Event, _ view: DetailScreenState) -> some View {
        InkButton(title: view.action.title, enabled: view.action.isEnabled && !view.mutating) {
            if !actions.perform(view.action, on: event, signedIn: view.signedIn) { auth = .join }
        }
    }
}

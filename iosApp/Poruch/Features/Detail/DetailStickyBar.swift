import SwiftUI
import Shared

extension EventDetailView {
    /// Корінець-панель з превʼю: кремовий друк, пунктир відриву вгорі, без бічного корінця.
    func stickyBar(_ event: Event, _ view: DetailScreenState) -> some View {
        VStack(alignment: .leading, spacing: Space.md) {
            if orgView(view) {
                orgBar(event, view)
            } else {
                let layout = typeSize.isAccessibilitySize
                    ? AnyLayout(VStackLayout(alignment: .leading, spacing: Space.md)) : AnyLayout(HStackLayout(spacing: Space.md))
                layout {
                    summary(event, view).frame(maxWidth: .infinity, alignment: .leading)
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
                        cardMainAction(event, view)
                    }
                }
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

    /// Одна дія на стан: повернути, показати свій, купити чи записатись.
    @ViewBuilder private func cardMainAction(_ event: Event, _ view: DetailScreenState) -> some View {
        if view.refundable, let listing = view.listing {
            barButton(Copy.card_refund) {
                if listing.sellers.count == 1 { actions.openSeller(listing.sellers[0], of: event, from: "refund") } else { sheet = .tickets }
            }
        } else if view.guestBar is DetailBarOwnTicket {
            barButton(Copy.wallet_show) {
                if view.myTickets.count == 1 { model.root.shownTicket = TicketRoute(id: view.myTickets[0].id) } else { sheet = .tickets }
            }
        } else if view.action == .tickets {
            barButton(view.actionTitle) { _ = actions.perform(.tickets, on: event, signedIn: view.signedIn) }
        } else if view.action != .none, view.action != .cancelled {
            primaryAction(event, view)
        }
    }

    private func barButton(_ title: String, _ action: @escaping () -> Void) -> some View {
        InkButton(title: title, enabled: !screen.state.mutating, action: action)
            .fixedSize(horizontal: !typeSize.isAccessibilitySize, vertical: false)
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
            SecondaryButton(title: view.actionTitle, enabled: view.action.isEnabled && !view.mutating, lines: 3) {
                if !actions.perform(view.action, on: event, signedIn: view.signedIn) { auth = .join }
            }
            .frame(maxWidth: .infinity)
            // На AX3 напис поруч із корінцем обрізався; до AX1 вміщається в три рядки.
            .dynamicTypeSize(...DynamicTypeSize.accessibility1)
        } else {
            PrimaryButton(title: view.actionTitle, loading: view.mutating, enabled: view.action.isEnabled && !view.mutating) {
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

    /// Велике слово й під ним — звідки квитки чи скільки місць. Афіша відкриває шторку продавців, ціна зустрічі — як платити.
    private func summary(_ event: Event, _ view: DetailScreenState) -> some View {
        let title = view.guestBar.map(detailBarText)
        let sub = barSub(view, titled: title != nil)
        let paid = view.room.map { $0.price != nil && !view.ended && !view.cancelled } ?? false
        let opens = view.hasTicketsCard || view.canAddTicket || !view.myTickets.isEmpty
        let label = VStack(alignment: .leading, spacing: 4) {
            if let title {
                Text(title).font(PoruchFont.ticket(22, .title3)).foregroundStyle(Palette.ink).lineLimit(1).minimumScaleFactor(0.7)
            }
            // «Подію скасовано» вже у великому слові — двічі не пишемо.
            if !sub.isEmpty, sub != title {
                HStack(spacing: 4) {
                    Text(sub).lineLimit(3).multilineTextAlignment(.leading)
                    if paid { PoruchIcon(glyph: PoruchIcons.info, size: 15) }
                    else if opens { PoruchIcon(glyph: PoruchIcons.chevronDown, size: 14).rotationEffect(.degrees(180)) }
                }
                .font(PoruchFont.caption).foregroundStyle(event.isCalledOff ? Palette.danger : Palette.inkSecondary)
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .frame(minHeight: 44, alignment: .leading).contentShape(Rectangle())
        return Group {
            if paid || opens {
                Button { if paid { payInfoShown = true } else { sheet = .tickets } } label: { label }
                    .buttonStyle(PressableStyle())
                    .accessibilityElement(children: .combine)
                    .accessibilityHint(paid ? Copy.pay_info_a11y : Copy.listing_price_label)
            } else { label }
        }
        .popover(isPresented: $payInfoShown, arrowEdge: .bottom) {
            Text(event.gathering?.payOnline == true ? [Copy.price_pay_online_hint, refundText(event.gathering?.refundPolicy)].compactMap { $0 }.joined(separator: " ")
                : event.gathering?.prepay == true ? Copy.price_prepay_hint : Copy.price_pay_hint)
                .font(PoruchFont.subhead).foregroundStyle(Palette.ink)
                .fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: 280, alignment: .leading)
                .padding(Space.lg)
                .presentationCompactAdaptation(.popover)
        }
    }

    private func barSub(_ view: DetailScreenState, titled: Bool) -> String {
        if let listing = view.listing {
            guard titled, !view.cancelled, !view.ended, !listing.isWithdrawn, !view.sessionStarted else { return view.seatsSummary }
            if view.guestBar is DetailBarOwnTicket, let seats = view.myTickets.first.flatMap(ticketSeats) { return seats }
            let live = listing.sellers.filter { $0.live }.count
            return live > 1 ? Copy.card_sellers(live) : listing.fromInstagram || listing.byOrganizer ? listing.badge : listing.sourceName
        }
        return [view.room.flatMap { $0.price != nil && !view.ended && !view.cancelled ? payWhenText($0) : nil }, view.seatsSummary]
            .compactMap { $0 }.filter { !$0.isEmpty }.joined(separator: " · ")
    }
}

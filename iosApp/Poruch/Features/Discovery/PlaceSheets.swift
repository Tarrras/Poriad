import SwiftUI
import Shared

/// «Куди прийти без події»: перемикач кілець і ті самі місця списком — повна заміна мапи для VoiceOver.
struct PlacesView: View {
    let resetFilters: () -> Void
    /// Кличеться перед закриттям шторки.
    let openCard: (String) -> Void
    @Environment(\.appModel) private var appModel
    @Environment(\.dismiss) private var dismiss
    private var explore: ExploreScreenModel { appModel!.exploreScreen }
    private var view: ExploreScreenState { explore.state }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 2) {
                Text(Copy.place_cards_title).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
                Text(view.cityName).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
            }
            .padding(.horizontal, Space.page)
            .padding(.top, Space.lg)
            .padding(.bottom, Space.md)
            ScrollView {
                VStack(alignment: .leading, spacing: Space.lg) {
                    Toggle(isOn: Binding(get: { view.placesOnMap }, set: { explore.showPlaces($0) })) {
                        Text(Copy.place_cards_on_map).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                    }
                    .tint(Palette.settingsOn)
                    if view.placeCards.isEmpty {
                        Text(Copy.place_cards_filtered_out).font(PoruchFont.bodyText).foregroundStyle(Palette.inkSecondary)
                        SecondaryButton(title: Copy.reset_filters_action, action: showAll)
                    } else {
                        GroupedRows {
                            ForEach(Array(view.placeCards.enumerated()), id: \.element.id) { position, card in
                                if position > 0 { Divider().overlay(Palette.hairline).padding(.leading, Space.lg + 40 + Space.md) }
                                PlaceCardRow(card: card, distance: distanceLabel(view.kmTo(card: card), within: Int(view.nearWithinKm))) {
                                    openCard(card.id)
                                    dismiss()
                                }
                            }
                        }
                    }
                }
                .padding(.horizontal, Space.page)
                .padding(.bottom, Space.lg)
            }
        }
        .background(Palette.canvas)
    }

    private func showAll() {
        if view.activeFilters > 0 { resetFilters() }
        if view.district != nil { explore.showWholeCity() }
        if !view.searchText.isEmpty { appModel!.app.setSearchText(query: "") }
    }
}

struct PlaceCardView: View {
    /// Кличеться перед закриттям шторки.
    let openEvent: (String) -> Void
    @Environment(\.appModel) private var appModel
    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @Environment(\.dynamicTypeSize) private var typeSize
    /// Знімок: поки шторка закривається, у стані картки вже нема.
    @State private var shown: OpenCard?
    @State private var height: CGFloat = 420
    @State private var auth = false
    @State private var unfolded = false
    private var explore: ExploreScreenModel { appModel!.exploreScreen }

    var body: some View {
        ScrollView {
            if let open = explore.state.openCard ?? shown {
                content(open.card, events: open.events)
                    .onGeometryChange(for: CGFloat.self) { $0.size.height } action: { height = $0 }
            }
        }
        .scrollBounceBehavior(.basedOnSize)
        .onChange(of: explore.state.openCard, initial: true) { _, open in if let open { shown = open } }
        // Поверх картки, а не замість неї: після входу людина повертається до того самого місця.
        .sheet(isPresented: $auth) { NavigationStack { AuthView(reason: .follow) } }
        .presentationDetents([.height(height)])
        .presentationDragIndicator(.visible)
        .presentationBackground(Palette.canvas)
    }

    private func content(_ card: PlaceCard, events: [Event]) -> some View {
        VStack(alignment: .leading, spacing: Space.lg) {
            VStack(alignment: .leading, spacing: Space.xs) {
                HStack(spacing: Space.sm) {
                    Circle().fill(paint(card.genre)).frame(width: 10, height: 10)
                    Text(card.kind).font(PoruchFont.label).foregroundStyle(Palette.inkSecondary)
                }
                Text(card.place.name).font(PoruchFont.brandTitle2).kerning(-0.2).foregroundStyle(Palette.ink)
                    .accessibilityAddTraits(.isHeader)
            }
            VStack(alignment: .leading, spacing: Space.xs) {
                Text(Copy.place_card_about).font(PoruchFont.label).foregroundStyle(Palette.inkSecondary)
                Text(card.folds && !unfolded ? card.aboutBrief : card.about).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                    .lineLimit(card.folds && !unfolded ? Int(PlaceCardRules.shared.ABOUT_LINES) : nil)
                if card.folds && !unfolded {
                    Button(Copy.place_card_about_more) { unfolded = true }
                        .font(PoruchFont.button).foregroundStyle(Palette.ink).tapTarget()
                }
            }
            .padding(Space.lg)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Palette.surfaceMuted, in: RoundedRectangle(cornerRadius: Corner.md, style: .continuous))
            if !events.isEmpty {
                VStack(alignment: .leading, spacing: Space.sm) {
                    GroupLabel(title: Copy.place_card_events)
                    ForEach(events, id: \.id) { event in
                        EventResultRow(event: event) {
                            openEvent(event.id)
                            dismiss()
                        }
                        .cardSurface()
                    }
                }
            }
            if let now = card.now {
                VStack(alignment: .leading, spacing: Space.sm) {
                    GroupLabel(title: Copy.place_card_now)
                    Text(now).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
                }
            }
            VStack(alignment: .leading, spacing: Space.md) {
                fact(PoruchIcons.ticket, card.price ?? Copy.place_card_price_unknown)
                if let hours = card.hours { fact(PoruchIcons.clock, hours) }
                if !card.place.address.isEmpty { fact(PoruchIcons.pin, card.place.address) }
            }
            actions(card)
            VStack(alignment: .leading, spacing: 0) {
                Text(Copy.place_card_checked(dayMonth(card.checkedAt))).font(PoruchFont.caption).foregroundStyle(Palette.inkSecondary)
                Button(Copy.place_card_closed) { if let mail = closedMail(card) { openURL(mail) } }
                    .font(PoruchFont.button).foregroundStyle(Palette.ink).tapTarget()
            }
        }
        .fixedSize(horizontal: false, vertical: true)
        .padding(.horizontal, Space.page).padding(.top, Space.xl).padding(.bottom, Space.lg)
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    private func fact(_ glyph: PoruchGlyph, _ text: String) -> some View {
        HStack(alignment: .top, spacing: Space.md) {
            PoruchIcon(glyph: glyph, size: 18).foregroundStyle(Palette.inkSecondary).padding(.top, 2)
            Text(text).font(PoruchFont.bodyText).foregroundStyle(Palette.ink)
        }
        .accessibilityElement(children: .combine)
    }

    private struct Action: Identifiable {
        let id: String
        let title: String
        let run: () -> Void
    }

    /// Головна — перша, що є: сайт, дзвінок, маршрут. Решта по дві в ряд, а з великим шрифтом одна під одною.
    private func actions(_ card: PlaceCard) -> some View {
        var all: [Action] = []
        if let link = card.link, let url = URL(string: link) {
            all.append(Action(id: "site", title: card.isInstagram ? Copy.place_card_instagram : Copy.place_card_site) {
                explore.cardLink("site"); openURL(url)
            })
        }
        if let phone = card.phone, let url = URL(string: "tel:\(phone)") {
            all.append(Action(id: "call", title: Copy.place_card_call) { explore.cardLink("call"); openURL(url) })
        }
        all.append(Action(id: "route", title: Copy.open_in_maps) {
            explore.cardLink("route")
            SystemActions.openInMaps(latitude: card.place.latitude, longitude: card.place.longitude, label: card.place.name)
        })
        all.append(Action(id: "follow", title: explore.state.cardFollowing ? Copy.following : Copy.follow) {
            if !explore.toggleFollowCard() { auth = true }
        })
        let rest = Array(all.dropFirst())
        let columns = typeSize > .xxLarge ? 1 : 2
        return VStack(spacing: Space.sm) {
            PrimaryButton(title: all[0].title, action: all[0].run)
            ForEach(Array(stride(from: 0, to: rest.count, by: columns)), id: \.self) { start in
                HStack(spacing: Space.sm) {
                    ForEach(rest[start..<min(start + columns, rest.count)]) { SecondaryButton(title: $0.title, action: $0.run) }
                }
            }
        }
    }

    private func closedMail(_ card: PlaceCard) -> URL? {
        var mail = URLComponents()
        mail.scheme = "mailto"
        mail.path = LegalLinks.shared.SUPPORT_EMAIL
        mail.queryItems = [
            URLQueryItem(name: "subject", value: Copy.place_card_closed_subject(card.place.name)),
            URLQueryItem(name: "body", value: EventLinks.shared.place(placeId: card.id))
        ]
        return mail.url
    }
}

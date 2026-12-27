import Foundation

/// Тексти інтерфейсу. ЗГЕНЕРОВАНО tools/generate_copy.py з androidApp/src/main/res/values/strings.xml:
/// правити там, ключ той самий, що `R.string.<key>` на Android. Аргументи форматних рядків — рядки,
/// як у Swift-інтерполяції. Множини рахує `ukrainianPlural`.
enum Copy {
    static let brand_name = "Поряд"
    static let map = "Мапа"
    static let my_events = "Мої події"
    static let profile = "Профіль"
    static let music = "Музика"
    static let sport = "Спорт"
    static let art = "Мистецтво"
    static let food = "Їжа"
    static let games = "Ігри"
    static let outdoors = "На природі"
    static let comedy = "Стендап"
    static let kids = "Дітям"
    static let tours = "Екскурсії"
    static let category_other = "Інше"
    static let conference = "Конференції"
    static let cinema = "Кіно"
    static let social = "Зустрічі"
    static let back = "Назад"
    static let cancelled = "Подію скасовано"
    static func seats(_ a0: String) -> String { "Вільних місць: \(a0)" }
    static let login = "Увійти"
    static let leave = "Ви берете участь · вийти"
    static let full = "Місць немає"
    static let join = "Приєднатися"
    static let unsave = "Прибрати зі збережених"
    static let save = "Зберегти подію"
    static let edit = "Редагувати"
    static let cancel_event = "Скасувати подію"
    static let keep = "Залишити подію"
    static let nearby = "Поруч зі мною"
    static let any_date = "Будь-коли"
    static let today = "Сьогодні"
    static let tomorrow = "Завтра"
    static let underway_now = "Триває зараз"
    static func underway_until(_ a0: String) -> String { "до \(a0)" }
    static func series_also_at(_ a0: String) -> String { "і о \(a0)" }
    static let sessions_title = "Дати"
    static let similar_title = "Схоже цими днями"
    static let similar_evening = "Того ж вечора"
    static let similar_day = "Того ж дня"
    static let session_started = "Уже почався"
    static let session_started_hint = "Сеанс уже почався, квитки на нього не продають. Оберіть іншу дату."
    static let weekend = "Вихідні"
    static let location_fallback = "Місцеположення недоступне. Оберіть місто вручну через пошук."
    static let create = "Створити подію"
    static let city_search = "Пошук міста"
    static let city = "Місто"
    static let close = "Закрити"
    static let search_here = "Шукати тут"
    static let guest_title = "Ваші люди — поруч"
    static let account_title = "Ви з нами"
    static let guest_description = "Увійдіть, щоб приєднуватись, створювати власні зустрічі й стежити за закладами та організаторами."
    static let logout = "Вийти з профілю"
    static let name = "Імʼя"
    static let email = "Електронна пошта"
    static let title = "Назва події"
    static let description = "Опис"
    static let address = "Адреса та місце зустрічі"
    static let starts = "Початок"
    static let ends = "Закінчення"
    static let timezone = "Часовий пояс"
    static func timezone_local(_ a0: String, _ a1: String) -> String { "Місцевий час, \(a0) · \(a1)" }
    static let timezone_differs = "Години вище — за цим часом, а не за вашим телефоном."
    static let capacity = "Кількість місць"
    static let next = "Далі"
    static let publish = "Опублікувати"
    static let new_password = "Новий пароль"
    static let new_password_subtitle = "Придумайте новий пароль для входу — він збережеться для вашого профілю."
    static let save_password = "Зберегти пароль"
    static let password_confirm_label = "Повторіть пароль"
    static let err_passwords_mismatch = "Паролі не збігаються"
    static let update_password = "Змінити пароль"
    static let forgot_password = "Забули пароль?"
    static let auth_reset_title = "Відновити пароль"
    static let auth_reset_subtitle = "Вкажіть пошту профілю — надішлемо лист із посиланням для нового пароля."
    static let auth_reset_send = "Надіслати лист"
    static let auth_reset_back = "Назад до входу"
    static let photo_error = "Оберіть JPEG, PNG або WebP розміром до 5 МБ."
    static let reminders = "Сповіщення про мої події"
    static func reminder_body(_ a0: String) -> String { "Початок за годину · \(a0)" }
    static func reminder_saved_body(_ a0: String, _ a1: String) -> String { "Завтра о \(a0) · \(a1)" }
    static func reminder_ticket_start(_ a0: String) -> String { "Початок о \(a0)" }
    static let analytics = "Аналітика"
    static let analytics_note = "Псевдонімна статистика використання й звіти про збої. Без реклами."
    static let digest = "Що поруч цього тижня"
    static let digest_note = "Раз чи двічі на тиждень, коли вам зручно. Одна подія, варта уваги, і скільки ще поруч."
    static func digest_title(_ a0: String, _ a1: String) -> String { "\(a0): \(a1) на вихідних" }
    static func digest_title_2(_ a0: String, _ a1: String) -> String { "Що робити на вихідних? \(a0): \(a1)" }
    static func digest_title_3(_ a0: String, _ a1: String) -> String { "Є куди на вихідних. \(a0): \(a1)" }
    static func digest_title_4(_ a0: String, _ a1: String) -> String { "\(a0), субота й неділя: \(a1)" }
    static let digest_nearby = "Поруч"
    static func digest_more(_ a0: String, _ a1: String) -> String { "\(a0) та ще \(a1)" }
    static func digest_title_period(_ a0: String, _ a1: String, _ a2: String) -> String { "\(a0) \(a1): \(a2)" }
    static func digest_lead(_ a0: String, _ a1: String) -> String { "\(a0) — \(a1)" }
    static func digest_lead_more(_ a0: String, _ a1: String, _ a2: String) -> String { "\(a0) — \(a1) · і ще \(a2)" }
    static func digest_reason_followed(_ a0: String) -> String { "від \(a0)" }
    static let digest_reason_company = "на неї шукають компанію"
    static let digest_reason_one_night = "один вечір у місті"
    static let digest_reason_for_you = "під ваші інтереси"
    static let digest_reason_near = "біля вас"
    static let collection_for_you = "для вас"
    static let collection_later = "ще встигнете"
    static let collection_week = "на тиждень"
    static let collection_this_week = "цього тижня"
    static let collection_weekend = "на вихідних"
    static let collection_weekdays = "у будні"
    static let collection_two_days = "сьогодні й завтра"
    static let collection_until_1 = "до понеділка"
    static let collection_until_2 = "до вівторка"
    static let collection_until_3 = "до середи"
    static let collection_until_4 = "до четверга"
    static let collection_until_5 = "до пʼятниці"
    static let collection_until_6 = "до суботи"
    static let collection_until_7 = "до неділі"
    static let collection_saved = "збережено"
    static func collection_all(_ a0: String) -> String { "Усе місто \(a0)" }
    static func collection_more(_ a0: String) -> String { "ще \(a0)" }
    static let deck_title = "Ваш тиждень"
    static let deck_subtitle = "«Так» — збережемо й нагадаємо ввечері напередодні"
    static func deck_progress(_ a0: String, _ a1: String) -> String { "\(a0) з \(a1)" }
    static let deck_yes = "Так"
    static let deck_no = "Ні"
    static let deck_saved = "Збережено"
    static let deck_done_title = "Ваш тиждень зібрано"
    static let deck_done_body = "Нагадаємо ввечері напередодні й скажемо, коли зʼявиться щось схоже."
    static let deck_empty_title = "Нічого не зачепило?"
    static let deck_empty_body = "На мапі — усе місто, а «Для вас» підлаштується під те, що ви відкриваєте."
    static let deck_remind = "Нагадати мені"
    static let deck_finish = "Готово"
    static let deck_more = "Детальніше"
    static let deck_row_subtitle = "Кілька подій під вас: «так» чи «ні»"
    static let digest_prompt_title = "Надсилати вам таке?"
    static let digest_prompt_body = "Одне-два сповіщення на тиждень, вимкнути можна в профілі."
    static let digest_prompt_yes = "Так, надсилати"
    static let digest_every_none = "Сповіщати"
    static func digest_every_at(_ a0: String, _ a1: String) -> String { "\(a0) о \(a1)" }
    static func digest_every_two(_ a0: String, _ a1: String) -> String { "\(a0) і \(a1)" }
    static let digest_every_a11y = "Коли надсилати підбірку"
    static let digest_every_1 = "щопонеділка"
    static let digest_every_2 = "щовівторка"
    static let digest_every_3 = "щосереди"
    static let digest_every_4 = "щочетверга"
    static let digest_every_5 = "щопʼятниці"
    static let digest_every_6 = "щосуботи"
    static let digest_every_7 = "щонеділі"
    static func digest_every_morning(_ a0: String) -> String { "\(a0) зранку" }
    static func digest_every_evening(_ a0: String) -> String { "\(a0) ввечері" }
    static let digest_bell_first = "Перший дзвоник"
    static let digest_bell_second = "Другий дзвоник"
    static func digest_bell_send(_ a0: String) -> String { "Надсилати \(a0)" }
    static let digest_bell_send_two = "Надсилати двічі на тиждень"
    static let digest_bell_add = "Ще один дзвоник"
    static let digest_bell_remove = "Прибрати цей дзвоник"
    static let digest_bell_off = "Не надсилати"
    static let digest_bell_empty = "Тут поки менше трьох подій"
    static let digest_bell_empty_body = "Тоді промовчимо: порожніх сповіщень не надсилаємо."
    static let digest_prompt_no = "Не зараз"
    static let reminder_exact = "Зараз нагадування може спізнитися до години. Щоб воно приходило рівно за годину, дозвольте «Будильники й нагадування»."
    static let reminder_exact_allow = "Дозволити"
    static let reminder_permission = "Сповіщення вимкнено. Їх можна дозволити в налаштуваннях Android."
    static let interests = "Ваші інтереси"
    static let retake_quiz = "Пройти опитування"
    static let notifications_section = "Сповіщення"
    static let privacy_section = "Приватність і безпека"
    static let open_settings = "Відкрити налаштування"
    static let remove_photo_undo = "Фото прибереться після «Зберегти»"
    static let clear_search = "Очистити пошук"
    static let filters = "Фільтри"
    static let going = "Ви йдете"
    static let stamp_request = "Запит"
    static let stamp_pay = "Чекає оплати"
    static let stamp_waitlist = "Черга"
    static func seats_left(_ a0: String) -> String { "Лишилось \(a0) місць" }
    static func attendees(_ a0: String, _ a1: String) -> String { "\(a0) з \(a1) учасників" }
    static let search_placeholder = "Подія, місце або тема"
    static let show_list = "Показати списком"
    static let show_map = "Показати на мапі"
    static let categories = "Категорії"
    static let date = "Коли"
    static let pick_date = "Оберіть дату"
    static let pick_time = "Оберіть час"
    static let start_date = "Дата початку"
    static let start_time = "Час початку"
    static let end_date = "Дата закінчення"
    static let end_time = "Час закінчення"
    static let previous_month = "Попередній місяць"
    static let next_month = "Наступний місяць"
    static let reset_filters = "Скинути"
    static let apply = "Готово"
    static let organizing = "Організовую"
    static let saved = "Збережені"
    static let event_ended = "Подію завершено"
    static let went = "Ви були"
    static let rate_title = "Як пройшло?"
    static let rate_comment = "Кілька слів організатору"
    static let rate_send = "Надіслати"
    static let rate_update = "Оновити оцінку"
    static let rate_change = "змінити"
    static let rate_skip = "Пропустити"
    static let rate_optional = "Необовʼязково"
    static let rate_low = "Не моє"
    static let rate_high = "Чудово"
    static let rate_liked = "Що сподобалось"
    static let rate_tag_atmosphere = "Атмосфера"
    static let rate_tag_organization = "Організація"
    static let rate_tag_place = "Місце"
    static let rate_tag_people = "Люди"
    static let rate_tag_on_time = "Почали вчасно"
    static let rate_tag_music = "Музика"
    static let rate_tag_sound = "Звук"
    static let rate_tag_humor = "Жарти"
    static let rate_tag_host = "Ведучий"
    static let rate_tag_program = "Програма"
    static let rate_tag_coach = "Тренер"
    static let rate_tag_workout = "Тренування"
    static let rate_tag_route = "Маршрут"
    static let rate_tag_views = "Краєвиди"
    static let rate_tag_pace = "Темп"
    static let rate_tag_guide = "Гід"
    static let rate_tag_stories = "Історії"
    static let rate_tag_food = "Їжа"
    static let rate_tag_drinks = "Напої"
    static let rate_tag_game_choice = "Вибір ігор"
    static let rate_tag_rules = "Пояснили правила"
    static let rate_tag_conversation = "Розмови"
    static let rate_tag_kids_liked = "Дітям сподобалось"
    static let rate_tag_safety = "Безпечно"
    static let rate_tag_speakers = "Спікери"
    static let rate_tag_useful = "Корисно"
    static let rate_tag_networking = "Нетворкінг"
    static func rate_star(_ a0: String) -> String { "\(a0) з 5" }
    static let ratings_title = "Відгуки учасників"
    static func ratings_summary(_ a0: String, _ a1: String) -> String { "★ \(a0) з 5 · оцінок: \(a1)" }
    static let ratings_empty = "Учасники ще не оцінили зустріч. Оцінити можна протягом 14 днів після завершення."
    static let msg_rating_sent = "Дякуємо за оцінку"
    static let guest_empty = "Тут буде збережене"
    static let guest_saved_hint = "Збережіть подію — і ввечері напередодні ми про неї нагадаємо"
    static let guest_saved_note = "Збережене живе на цьому телефоні. Увійдіть, щоб не загубити."
    static let about_event = "Про подію"
    static let organizer_short = "Організатор"
    static func hosted_by(_ a0: String) -> String { "Збирає \(a0)" }
    static let when_label = "Коли"
    static let `where` = "Де"
    static let create_banner_subtitle = "Посилання для компанії — за хвилину"
    static let profile_guest_cta = "Увійти"
    static let about_app = "Про застосунок"
    static let privacy_policy = "Політика конфіденційності"
    static let terms_of_use = "Умови користування"
    static let contact_support = "Написати в підтримку"
    static let share_app = "Поділитися застосунком"
    static func share_app_text(_ a0: String) -> String { "Знаходжу концерти, настолки й зустрічі поруч у застосунку «Поряд». Спробуй: \(a0)" }
    static let rate_app = "Оцінити застосунок"
    static let rate_app_subtitle = "Відгук у Google Play допомагає нам рости"
    static func app_version(_ a0: String) -> String { "Версія \(a0)" }
    static let mail_unavailable = "Немає поштового застосунку"
    static let delete_account = "Видалити профіль"
    static let delete_account_title = "Видалити профіль?"
    static let delete_account_body = "Профіль, участь у подіях, повідомлення та фото буде видалено. Опубліковані вами події буде скасовано. Цю дію не можна скасувати."
    static let delete_account_confirm = "Видалити"
    static let delete_account_who = "БУДЕ ВИДАЛЕНО ПРОФІЛЬ"
    static func delete_account_methods(_ a0: String) -> String { "Входи в нього: \(a0). Це один профіль — він зникне разом з усіма способами входу." }
    static let sign_in_method_email = "пошта"
    static let delete_account_cancel = "Скасувати"
    static let msg_account_deleted = "Обліковий запис видалено"
    static func auth_consent(_ a0: String, _ a1: String) -> String { "Продовжуючи, ви підтверджуєте, що вам уже є 18, і погоджуєтесь з \(a0) та \(a1)" }
    static let auth_consent_terms = "Умовами користування"
    static let auth_consent_privacy = "Політикою конфіденційності"
    static let about_app_body = "«Поряд» — події та люди у вашому місті. Мапа: MapLibre та OpenFreeMap."
    static func events_here(_ a0: String) -> String { "Тут подій: \(a0)" }
    static let show_all_events = "Показати всі події"
    static func home_switch_city(_ a0: String) -> String { "Показати події в місті \(a0)" }
    static func home_switch_city_hint(_ a0: String) -> String { "Пошук за словом іде лише в межах міста \(a0)." }
    static func events_found(_ a0: String) -> String { "Знайдено подій: \(a0)" }
    static func home_search_in_city(_ a0: String) -> String { "Шукати в місті \(a0)" }
    static let home_search_everywhere = "Пошук усюди"
    static let cancel = "Скасувати"
    static let search_hint_title = "Шукайте за назвою, місцем чи виконавцем"
    static func search_hint_in_city(_ a0: String) -> String { "Шукаємо в місті \(a0)" }
    static let search_hint_everywhere = "Шукаємо в усіх містах"
    static let everywhere = "Усюди"
    static let search_everywhere = "Шукати усюди"
    static func search_events_group(_ a0: String) -> String { "Події · \(a0)" }
    static let search_districts_group = "Райони"
    static let district_chip = "Район"
    static let search_localities_group = "Місцевості"
    static func locality_radius(_ a0: String) -> String { "\(a0) км навколо" }
    static let district_no_events = "Поки без подій"
    static func district_former(_ a0: String) -> String { "раніше \(a0)" }
    static let search_places_group = "Місця"
    static let search_artists_group = "Артисти"
    static let show_more = "Показати ще"
    static func nothing_found_city_hint(_ a0: String) -> String { "У місті \(a0) за цим запитом нічого. Пошукайте в усіх містах або спробуйте інше слово." }
    static let area_custom = "В області, яку ви обрали на мапі"
    static let area_stack = "Усе, що стоїть на обраному піні"
    static let nearer_me = "Ближче до мене"
    static let nearer_me_denied = "Без геолокації не знаємо, що ближче, тож список лишився за вашими інтересами. Її можна дозволити в налаштуваннях."
    static func distance_within(_ a0: String) -> String { "до \(a0) км" }
    static func distance_km(_ a0: String) -> String { "\(a0) км" }
    static let nothing_here = "Тут поки тихо"
    static let nothing_here_hint = "Змініть область мапи, дату або категорію — і події знайдуться."
    static let nothing_here_stack = "Під ці фільтри тут нічого нема. Скиньте їх — і побачите все, що тут є."
    static func nothing_in_district(_ a0: String) -> String { "У \(a0) подій поки нема." }
    static func nothing_near_locality(_ a0: String) -> String { "\(a0): поблизу подій поки нема." }
    static let whole_city = "Усе місто"
    static func nothing_for_query_district(_ a0: String, _ a1: String) -> String { "Подій зі словом «\(a0)» нема, а \(a1) є." }
    static let show_district = "Показати район"
    static let show_locality = "Показати місцевість"
    static func nothing_for_query(_ a0: String) -> String { "За запитом «\(a0)» подій нема. Спробуйте інше слово чи назву закладу." }
    static let reset_filters_action = "Скинути фільтри"
    static let filters_reset = "Фільтри скинуто"
    static func request_declined(_ a0: String) -> String { "Відхилено: \(a0)" }
    static let going_nothing_ahead_title = "Попереду поки нічого"
    static let going_nothing_ahead_text = "Знайдіть, куди піти сьогодні чи на вихідних"
    static let undo = "Повернути"
    static let show_nothing = "Нічого не знайдено"
    static let from_people_hint = "Зустрічі з вільним місцем і афіші, на які шукають компанію"
    static func offline_count(_ a0: String) -> String { "Без мережі · \(a0)" }
    static let searching = "Шукаємо події…"
    static let recenter = "Повернутися до міста"
    static let map_error_short = "Мапа недоступна · Повторити"
    static func attendees_short(_ a0: String, _ a1: String) -> String { "\(a0) з \(a1)" }
    static let home = "Головна"
    static let home_title = "Що поруч"
    static let home_search_action = "Пошук"
    static let home_yours = "Ваше"
    static let home_create_title = "Організувати подію"
    static let home_create_subtitle = "Зберіть людей на настолки, пробіжку чи кіно"
    static let from_people = "Від людей"
    static let home_with_whom = "З ким піти"
    static func home_waiting_more(_ a0: String) -> String { "Чекають відповіді: ще \(a0)" }
    static let home_waiting_more_hint = "Чати й запити — у «Моїх подіях»"
    static let guest_home_slim = "Увійти, щоб приєднуватись до зустрічей"
    static let feed_all = "Усе"
    static let home_in_city = "У місті"
    static func home_all_count(_ a0: String) -> String { "Усі \(a0)" }
    static let home_role_organizer = "Ваша подія"
    static func home_requests_short(_ a0: String) -> String { "Запити · \(a0)" }
    static func home_chat_preview(_ a0: String, _ a1: String) -> String { "\(a0): «\(a1)»" }
    static func home_chat_a11y(_ a0: String) -> String { "Чат, нових повідомлень: \(a0)" }
    static func home_follows_more(_ a0: String, _ a1: String) -> String { "\(a0) та ще \(a1)" }
    static let picked_for_you = "Для вас"
    static let on_map = "На мапі"
    static let editor_mode_edit = "Редагування"
    static let editor_start_over = "Почати заново"
    static let editor_start_over_title = "Стерти чернетку?"
    static let editor_start_over_explain = "Назва, опис, місце й час зникнуть, і ви почнете з порожньої форми."
    static let editor_delete_draft = "Стерти чернетку"
    static let editor_discard_title = "Відкинути зміни?"
    static let editor_discard_explain = "Подія лишиться такою, як була до редагування."
    static let editor_discard = "Відкинути зміни"
    static let editor_keep_editing = "Редагувати далі"
    static let category_single = "Категорія"
    static let editor_about_title = "Що плануєте?"
    static let editor_place_title = "Де зустрічаємось?"
    static let editor_schedule_title = "Коли?"
    static let continue_with_google = "Продовжити з Google"
    static let auth_or_email = "або поштою"
    static let google_no_account = "На пристрої немає акаунта Google. Додайте його в налаштуваннях або увійдіть поштою."
    static let google_sign_in_failed = "Не вдалося увійти через Google. Спробуйте ще раз або увійдіть поштою."
    static let auth_birth_date_title = "Ще один крок"
    static let auth_birth_date_continue = "Продовжити"
    static let my_events_subtitle = "Плани, власні зустрічі й збережене в одному місці"
    static let calendar_short = "Календар"
    static let onboarding_welcome_title = "Місто багатше, ніж здається"
    static let onboarding_slogan = "Є куди.\nБуде з ким."
    static let onboarding_welcome_body = "Кілька питань — і «Поряд» показуватиме спершу те, що вам підходить. Відповіді лишаються на цьому пристрої, змінити їх можна будь-коли у профілі."
    static let onboarding_start = "Почати"
    static let onboarding_skip = "Пропустити"
    static func onboarding_step(_ a0: String, _ a1: String) -> String { "Крок \(a0) з \(a1)" }
    static let onboarding_interests_title = "Що вам цікаво?"
    static let onboarding_interests_hint = "Оберіть будь-скільки категорій — події з них будуть вище у списках."
    static let onboarding_times_title = "Коли вам зручно?"
    static let onboarding_times_hint = "Підіймемо вище те, на що ви встигаєте."
    static let onboarding_crowd_title = "Який формат?"
    static let onboarding_finish = "Готово"
    static let tip_done = "Зрозуміло"
    static func tip_step(_ a0: String, _ a1: String) -> String { "Підказка \(a0) з \(a1)" }
    static let tip_city_title = "Ваше місто"
    static let tip_city_body = "Головна й мапа показують події тут. Торкніться назви, щоб обрати інше місто."
    static let tip_map_title = "Усе місто на мапі"
    static let tip_map_body = "Події поруч — на мапі чи списком. Фільтри за датою й категорією допоможуть знайти своє."
    static let tip_create_title = "Своя зустріч"
    static let tip_create_body = "Не знайшли, що шукали? Запропонуйте свою зустріч — люди поруч побачать її й зможуть приєднатися."
    static let tip_companion_title = "Не хочете йти самі?"
    static let tip_sheet_title = "Список під мапою"
    static let tip_sheet_body = "Торкніться лічильника чи потягніть шторку вгору — там ті самі події списком. Пін із числом — кілька подій в одному місці."
    static let tip_invite_title = "Покликати з собою"
    static let tip_invite_body = "Друг отримає посилання на подію й побачить, що кличете саме ви: ваше ім’я й фото з профілю."
    static let tip_companion_body = "Натисніть — і побачите, хто ще хоче піти на цю подію. Ім'я та фото відкриваються лише тим, хто теж шукає компанію."
    static let slot_weekday_day = "Будні, вдень"
    static let slot_weekday_day_hint = "До 17:00"
    static let slot_weekday_evening = "Будні, ввечері"
    static let slot_weekday_evening_hint = "Після 17:00"
    static let slot_weekend_day = "Вихідні, вдень"
    static let slot_weekend_day_hint = "Субота й неділя до 17:00"
    static let slot_weekend_evening = "Вихідні, ввечері"
    static let slot_weekend_evening_hint = "Субота й неділя після 17:00"
    static let crowd_intimate = "Камерний"
    static let crowd_intimate_hint = "До 12 місць"
    static let crowd_medium = "Середній"
    static let crowd_medium_hint = "13–40 місць"
    static let crowd_any = "Будь-який"
    static let crowd_any_hint = "Розмір не має значення"
    static let birth_date = "Дата народження"
    static let birth_date_hint = "«Поряд» — застосунок для повнолітніх. Дату видно лише вам."
    static let birth_date_placeholder = "Оберіть дату"
    static let confirm_age_title = "Підтвердьте вік"
    static let age_from = "Вік від"
    static let age_to = "Вік до"
    static let age_to_placeholder = "Без обмеження"
    static func age_limit_hint(_ a0: String) -> String { "Мінімум \(a0) — молодших у застосунку немає." }
    static let link_only_label = "Лише за посиланням"
    static let link_only_hint = "Не на мапі й не в пошуку — прийдуть ті, кому надішлете посилання"
    static let link_only_stamp = "За посиланням"
    static let address_hidden_label = "Адреса — лише учасникам"
    static let address_hidden_hint = "Точну адресу й мітку на мапі побачать лише підтверджені учасники. Іншим — тільки місто"
    static let address_after_approval = "адреса — після підтвердження"
    static let address_after_join = "адреса — після запису"
    static let approval_label = "Підтверджувати учасників"
    static let approval_hint = "Ви вирішуєте, хто приєднається до події."
    static let approval_guest_hint = "Організатор підтверджує кожного гостя."
    static let contact_label = "Чат учасників"
    static let contact_placeholder = "https://t.me/…"
    static let contact_editor_hint = "Посилання на Telegram, Instagram, Viber тощо. Його побачать лише ви та підтверджені учасники. За вміст чату відповідаєте ви."
    static let contact_section = "Звʼязок з учасниками"
    static let contact_open = "Відкрити посилання"
    static let contact_members_hint = "Посилання від організатора. Бачать лише учасники події."
    static let chat_open = "Чат учасників"
    static let chat_open_hint = "Пишуть лише організатор і підтверджені учасники."
    static let ask_organizer = "Запитати організатора"
    static let ask_organizer_mine = "Ваше питання організатору"
    static let questions_section = "Питання до вас"
    static let questions_section_hint = "Бачите лише ви й людина, яка питає."
    static let question_subtitle = "Бачите лише ви й організатор"
    static func question_from(_ a0: String) -> String { "Питає \(a0)" }
    static func thread_with(_ a0: String) -> String { "Розмова: \(a0)" }
    static let question_placeholder = "Напишіть організатору…"
    static let question_reply_placeholder = "Повідомлення…"
    static let question_empty_title = "Що хочете дізнатися?"
    static let question_empty_hint = "Що взяти, чи можна з другом, як знайти місце — організатор відповість тут. Учасники цієї розмови не бачать."
    static let question_empty_title_org = "Напишіть першим"
    static let question_empty_hint_org = "Цю розмову бачите лише ви й людина. Учасники її не бачать."
    static let pay_empty_title_org = "Напишіть, як оплатити"
    static let pay_empty_hint_org = "Картка, IBAN чи банка — лише тут. Людина скопіює номер одним дотиком, а скріншот оплати надішле сюди."
    static let pay_empty_title_mine = "Заявку надіслано"
    static let pay_empty_hint_mine = "Організатор напише тут, як оплатити. Можете написати й самі."
    static func pay_thread_details_org(_ a0: String) -> String { "\(a0) хоче прийти · напишіть, як оплатити" }
    static func pay_thread_waiting_org(_ a0: String) -> String { "\(a0) хоче прийти · чекає оплати" }
    static func pay_thread_proof_org(_ a0: String) -> String { "\(a0) · скріншот надіслано, звірте з банком" }
    static func pay_thread_paid_org(_ a0: String) -> String { "\(a0) · оплачено, у списку" }
    static let pay_thread_details_mine = "Чекає оплати: організатор напише тут, як оплатити."
    static let pay_thread_waiting_mine = "Оплатіть за реквізитами й надішліть сюди скріншот."
    static let pay_thread_proof_mine = "Скріншот надіслано: організатор звірить оплату й підтвердить заявку."
    static let pay_thread_paid_mine = "Оплачено — ви в списку."
    static let chat_title = "Чат події"
    static let chat_placeholder = "Написати учасникам…"
    static let chat_send = "Надіслати"
    static let chat_member = "Учасник"
    static let chat_empty_title = "Поки тихо"
    static let chat_empty_hint = "Напишіть першим: де зустрітись, що взяти, як упізнати одне одного."
    static let chat_unavailable_title = "Чат ще недоступний"
    static let chat_unavailable_hint = "Сервер ще не оновлено. Спробуйте пізніше."
    static let chat_disclaimer = "Повідомлення пишуть учасники. «Поряд» їх не перевіряє. На образи чи спам можна поскаржитись, затиснувши повідомлення."
    static func chat_subtitle(_ a0: String) -> String { "\(a0) · організатор і підтверджені" }
    static let chat_subtitle_plain = "Чат учасників"
    static let chat_today = "Сьогодні"
    static let chat_yesterday = "Вчора"
    static let chat_copy = "Скопіювати"
    static let chat_copied = "Скопійовано"
    static let chat_delete_title = "Видалити повідомлення?"
    static let chat_delete_body = "Його не побачить ніхто з учасників."
    static let chat_delete_confirm = "Видалити"
    static let chat_delete_keep = "Залишити"
    static let chat_you = "Ви"
    static let chat_read_only = "Чат закрито: подію скасовано або вона давно минула."
    static let chat_delete = "Видалити"
    static let chat_report = "Поскаржитись"
    static let chat_block = "Заблокувати автора"
    static let chat_report_title = "Поскаржитись на повідомлення"
    static func chat_preview(_ a0: String, _ a1: String) -> String { "\(a0): \(a1)" }
    static let chat_notification_channel = "Повідомлення в чатах"
    static func tab_badge_a11y(_ a0: String, _ a1: String) -> String { "\(a0), чекають відповіді: \(a1)" }
    static func unread_messages_a11y(_ a0: String) -> String { "нових повідомлень: \(a0)" }
    static let err_not_member = "Писати можуть лише організатор і підтверджені учасники"
    static let err_chat_closed = "Чат закрито: подія давно минула"
    static let err_too_many_messages = "Забагато повідомлень поспіль. Зачекайте хвилину"
    static let err_invalid_message = "Повідомлення порожнє або задовге (до 2000 символів)"
    static let err_payment_terms = "Спершу погодьтеся з умовами оплати онлайн — і подайте заявку ще раз"
    static let err_paid_events_active = "Спершу скасуйте події з оплатою онлайн, на які вже записались: гроші учасникам повертаєте ви"
    static let err_payment_details = "Номер картки, IBAN чи посилання на оплату тут писати не можна. Про оплату домовляються в чаті учасників, який додав організатор, чи на місці"
    static let proof_attach = "Надіслати скріншот оплати"
    static let proof_hint = "Оплатили? Надішліть скріншот кнопкою «+» — його побачить лише організатор."
    static let proof_open = "Скріншот оплати"
    static let proof_unavailable = "Скріншот недоступний"
    static let payment_warning = "Оплата йде організатору напряму. «Поряд» не приймає оплату й не відповідає за неї."
    static let pay_report = "Сумніваєтесь? Поскаржитись"
    static let copy_number = "Скопіювати номер"
    static let pay_details_again = "Вставити ті самі реквізити"
    static let refund_before_48h = "Повне повернення, якщо скасувати заявку щонайменше за 48 год до початку."
    static let refund_before_24h = "Повне повернення, якщо скасувати заявку щонайменше за 24 год до початку."
    static let refund_cancel_only = "Гроші повертаються, лише якщо подію скасують."
    static let refund_organizer_cancels = "Скасує організатор — поверне все."
    static let pay_terms_title = "Оплата напряму організатору"
    static let pay_terms_body = "Заявка — це розмова з організатором: він напише, як оплатити, ви надішлете скріншот, а він підтвердить оплату."
    static let pay_terms_direct = "Гроші йдуть організатору напряму. «Поряд» не приймає оплату й не відповідає за неї."
    static let pay_terms_doubt = "Сумніваєтесь в організаторі — не платіть і поскаржтеся в розмові."
    static let pay_terms_agree = "Погоджуюсь і подаю заявку"
    static let pay_thread_cancelled_mine = "Подію скасовано. Якщо ви вже оплатили, організатор має повернути гроші — напишіть йому тут."
    static let pay_thread_cancelled_org = "Подію скасовано · поверніть гроші тим, хто оплатив"
    static let pay_proof_sent = "Скріншот надіслано"
    static func pay_expected(_ a0: String) -> String { "Очікувано: \(a0)" }
    static let approve_paid = "Оплату отримано"
    static let request_chat = "Розмова"
    static let person_write = "Написати"
    static let contact_confirm_title = "Відкрити посилання від організатора?"
    static func contact_confirm_body(_ a0: String) -> String { "Ви переходите на \(a0). Це посилання додав організатор події. «Поряд» не перевіряє його і не відповідає за вміст сторінки чи чату за ним. Не переходьте, якщо не довіряєте організатору." }
    static let contact_confirm_open = "Перейти"
    static let field_contact_url = "Посилання на чат — лише https://, без пробілів"
    static let request_notification_channel = "Запити на участь"
    static let event_change_notification_channel = "Скасування й перенесення подій"
    static func age_badge_from(_ a0: String) -> String { "\(a0)+" }
    static func age_badge_range(_ a0: String, _ a1: String) -> String { "\(a0)–\(a1) років" }
    static let approval_badge = "За підтвердженням"
    static let requests_section = "Запити на участь"
    static let approve = "Прийняти"
    static let decline = "Відхилити"
    static let decline_confirm_title = "Відхилити заявку?"
    static func decline_confirm_body(_ a0: String) -> String { "\(a0) отримає сповіщення, що заявку відхилено." }
    static func decline_confirm_body_pay(_ a0: String) -> String { "\(a0) отримає сповіщення, що заявку відхилено. Якщо оплата вже прийшла, поверніть гроші: «Поряд» цього не робить." }
    static let request_join = "Надіслати запит"
    static let request_pending = "Запит надіслано"
    static let request_pending_hint = "Організатор ще не відповів"
    static let pay_chat_open = "Розмова з організатором"
    static let pay_waiting_hint = "Реквізити й підтвердження — у розмові"
    static let report = "Поскаржитись"
    static let report_event_title = "Поскаржитись на подію"
    static let report_user_title = "Поскаржитись на організатора"
    static let report_body = "Оберіть причину. Скаргу побачить лише модерація."
    static let report_details = "Що сталося (необовʼязково)"
    static let report_send = "Надіслати скаргу"
    static let reason_minors = "Небезпечно для неповнолітніх"
    static let reason_safety = "Загроза безпеці"
    static let reason_harassment = "Домагання або образи"
    static let reason_scam = "Шахрайство"
    static let reason_spam = "Спам"
    static let reason_other = "Інше"
    static let block_user = "Заблокувати організатора"
    static let block_user_title = "Заблокувати цю людину?"
    static let block_user_body = "Ви більше не побачите її подій, а вона — ваших. Скасувати можна у профілі."
    static let block_confirm = "Заблокувати"
    static let blocked_section = "Заблоковані"
    static let unblock = "Розблокувати"
    static let msg_request_sent = "Запит надіслано організатору"
    static let msg_report_sent = "Дякуємо. Модерація перегляне скаргу"
    static let msg_user_blocked = "Заблоковано"
    static let msg_age_confirmed = "Вік підтверджено"
    static let err_age_required = "Спершу вкажіть дату народження у профілі"
    static let err_too_young = "Ця подія — для старших учасників"
    static let err_too_old = "Ця подія — для молодших учасників"
    static let err_blocked = "Дія недоступна: когось із вас заблоковано"
    static let err_account_restricted = "Обліковий запис обмежено. Напишіть у підтримку"
    static let err_age_already_set = "Дату народження вже вказано. Змінити її може лише підтримка"
    static func err_underage(_ a0: String) -> String { "Реєстрація доступна з \(a0) років" }
    static let err_too_many_reports = "Забагато скарг поспіль. Спробуйте за годину"
    static let err_too_many_events = "Забагато подій за добу. Спробуйте завтра"
    static func field_age_limits(_ a0: String, _ a1: String) -> String { "Вік — від \(a0); «до» не менше за «від» і не більше \(a1)" }
    static let find_on_map = "Знайти на мапі"
    static let share = "Поділитися"
    static func share_event_text(_ a0: String, _ a1: String, _ a2: String, _ a3: String) -> String { "\(a0) · \(a1) · \(a2)\n\(a3)" }
    static let share_chooser = "Поділитися подією"
    static func invite_share_text(_ a0: String, _ a1: String, _ a2: String, _ a3: String) -> String { "Ходімо зі мною? \(a0) · \(a1) · \(a2)\n\(a3)" }
    static let invite_chooser = "Покликати з собою"
    static func invite_from(_ a0: String) -> String { "\(a0) кличе тебе" }
    static let companion_seek = "Шукаю компанію"
    static let companion_join = "Долучитися"
    static let companion_mine = "Ваш пошук"
    static let companion_full = "Місць немає"
    static func companion_parent(_ a0: String) -> String { "Разом на: \(a0)" }
    static let companion_sheet_body = "Зберіть невелику компанію й ідіть разом. Хто хоче долучитися, надсилає запит — ви вирішуєте, кого взяти. Лише 18+."
    static let companion_meet_time = "Час зустрічі"
    static func companion_lead(_ a0: String) -> String { "За \(a0) до початку" }
    static let companion_at_start = "На початку"
    static let companion_earlier = "Раніше"
    static let companion_later = "Пізніше"
    static let companion_meet_note = "Де зустрітись"
    static let companion_meet_note_hint = "Біля головного входу"
    static let companion_capacity = "Скільки людей шукаєте"
    static let companion_fewer = "Менше"
    static let companion_more = "Більше"
    static let companion_create = "Опублікувати й поділитися"
    static func companion_share_text(_ a0: String, _ a1: String, _ a2: String) -> String { "Шукаю компанію на \(a0), \(a1)\n\(a2)" }
    static let companion_share_chooser = "Поділитися пошуком компанії"
    static let companion_notification_channel = "Пошук компанії на збережені події"
    static let wallet_title = "Квитки"
    static let wallet_add_title = "Додати квиток"
    static let wallet_add_hint = "PDF чи фото. З Telegram чи пошти — «Поділитися» → «Поряд»"
    static let wallet_empty_title = "Поки жодного квитка"
    static let wallet_empty_text = "Додайте PDF чи фото квитка — на вході покажемо код великим і нагадаємо за годину. З Telegram чи пошти: «Поділитися» → «Поряд»."
    static let wallet_from_files = "З файлів"
    static let wallet_from_photos = "З фото"
    static let wallet_import_title = "Квиток"
    static let wallet_unreadable = "Не вдалося прочитати квиток — напишіть, що це й коли"
    static let wallet_name = "Назва"
    static let wallet_name_hint = "Наприклад, «Дюна»"
    static let wallet_place = "Місце"
    static let wallet_place_hint = "Кінотеатр, зал, клуб"
    static let wallet_when = "Коли"
    static let wallet_match = "Квиток на цю подію"
    static let wallet_save = "Додати квиток"
    static let wallet_failed = "Не вдалося відкрити файл. Підійде PDF або знімок квитка."
    static let wallet_reading = "Читаємо квиток…"
    static let wallet_duplicate_title = "Цей квиток уже є"
    static let wallet_show = "Показати квиток"
    static func wallet_past(_ a0: String) -> String { "Минулі квитки · \(a0)" }
    static let wallet_today = "Квитки на сьогодні"
    static func wallet_page(_ a0: String, _ a1: String) -> String { "Квиток \(a0) з \(a1)" }
    static func wallet_send_seat(_ a0: String) -> String { "Надіслати місце \(a0)" }
    static let wallet_together = "Квитків кілька: на вході гортайте від коду до коду або надішліть квиток тому, з ким ідете"
    static let wallet_whole = "Весь квиток"
    static let wallet_code = "Лише код"
    static let wallet_update = "Зберегти"
    static let wallet_remind_hint = "Перед початком нагадаємо й покажемо квиток"
    static func wallet_seat(_ a0: String, _ a1: String) -> String { "Ряд \(a0), місце \(a1)" }
    static func wallet_seat_only(_ a0: String) -> String { "Місце \(a0)" }
    static let wallet_delete = "Видалити квиток"
    static let wallet_delete_title = "Видалити квиток?"
    static let wallet_delete_body = "Файл зникне з телефона. Подія лишиться в збережених."
    static let wallet_yours = "Ваші квитки"
    static let wallet_yours_one = "Ваш квиток"
    static let wallet_have = "Вже маєте квиток?"
    static let wallet_have_hint = "Додайте PDF чи фото — на вході покажемо код великим"
    static let wallet_send = "Надіслати квиток"
    static func wallet_send_text(_ a0: String, _ a1: String) -> String { "Тримай квиток: \(a0) · \(a1)" }
    static let company_want = "Хочу піти з компанією"
    static let company_privacy = "Інші побачать спільні з вами інтереси. Ім'я та фото — лише ті, хто теж хоче піти."
    static let company_searching = "Ви шукаєте компанію"
    static let company_searching_note = "Скажемо, коли хтось знайдеться"
    static func company_shared(_ a0: String) -> String { "спільне з вами: \(a0)" }
    static let company_go_together = "Піти разом"
    static let company_waiting = "Чекаємо відповіді"
    static let company_wants_you = "Хоче піти з вами"
    static let company_ask_in = "Попроситися"
    static let company_together = "Ви йдете разом"
    static let company_photo_hint = "Додайте фото в профілі — побачите фото інших"
    static let company_by_yourself = "Зібрати компанію самому"
    static let company_by_yourself_note = "Оберіть час і місце зустрічі"
    static let company_none = "Поки ніхто не шукає"
    static let company_none_note = "Будьте першими — скажемо, щойно хтось долучиться"
    static let company_notification_channel = "Компанія на події"
    static let instagram = "Instagram"
    static let instagram_hint = "нікнейм"
    static let instagram_note = "Бачать лише ті, хто теж хоче піти з вами на подію і вказав свій."
    static let instagram_invalid = "Лише латиниця, цифри, крапка й підкреслення"
    static func curfew_left(_ a0: String, _ a1: String, _ a2: String) -> String { "Закінчиться о \(a0). Комендантська з \(a1) — до неї лишиться \(a2)" }
    static func curfew_during(_ a0: String, _ a1: String) -> String { "Закінчиться о \(a0), уже під час комендантської (з \(a1))" }
    static func duration_minutes(_ a0: String) -> String { "\(a0) хв" }
    static func duration_hours(_ a0: String) -> String { "\(a0) год" }
    static func duration_hours_minutes(_ a0: String, _ a1: String) -> String { "\(a0) год \(a1) хв" }
    static func shelter_kind_distance(_ a0: String, _ a1: String) -> String { "\(a0) · \(a1) м" }
    static let shelter_metro = "Метро"
    static let shelter_underpass = "Підземний перехід"
    static let shelter_parking = "Підземний паркінг"
    static let shelter_basement = "Укриття"
    static let shelter_accessible = "Є пандус"
    static let shelters_source = "Укриття — за відкритими даними КМДА. Тап відкриває маршрут."
    static let attendees_going = "Ідуть"
    static let calendar_unavailable = "Не знайшли застосунок календаря"
    static let open_in_maps = "Маршрут"
    static let maps_unavailable = "Не знайшли застосунок мап"
    static let venue = "Місце зустрічі"
    static let join_waitlist = "Стати в чергу"
    static let leave_waitlist = "Ви в черзі · вийти"
    static let in_queue = "У черзі"
    static let waitlist_hint = "Місць немає. Додамо вас, щойно звільниться місце."
    static let auth_welcome = "Увійти в «Поряд»"
    static let password_label = "Пароль"
    static let password_hint = "Щонайменше 8 символів"
    static let current_password_label = "Поточний пароль"
    static let show_password = "Показати пароль"
    static let hide_password = "Приховати пароль"
    static let email_placeholder = "you@example.com"
    static let err_network = "Немає звʼязку. Перевірте інтернет і спробуйте ще раз"
    static let err_not_configured = "Застосунок не налаштовано: бракує ключа Supabase"
    static let err_service = "Сервіс тимчасово недоступний. Спробуйте ще раз"
    static let err_rejected = "Не вдалося виконати дію. Перевірте дані та час події"
    static let err_too_many = "Забагато спроб. Спробуйте трохи пізніше"
    static let err_session_required = "Увійдіть у свій профіль"
    static let err_invalid_credentials = "Перевірте пошту й пароль. Якщо профілю ще нема — створіть його"
    static let err_email_not_confirmed = "Підтвердьте email за посиланням у листі"
    static let err_not_owner = "Ця дія доступна лише організатору"
    static let err_event_unavailable = "Подія недоступна"
    static let err_event_cancelled = "Подію скасовано"
    static let err_event_full = "Вільних місць уже немає"
    static let err_already_member = "Ви вже берете участь у цій події"
    static let err_organizer_cannot_join = "Ви організатор цієї події — місце гостя вам не потрібне"
    static let err_capacity_below_attendance = "Не можна зменшити кількість місць нижче за тих, хто вже йде"
    static let err_event_has_space = "У події вже є вільні місця — приєднуйтесь одразу"
    static let err_image_upload = "Не вдалося завантажити зображення"
    static let err_invalid_email = "Вкажіть коректний email"
    static let err_invalid_name = "Вкажіть імʼя від 2 до 60 символів"
    static let err_weak_password = "Пароль має містити щонайменше 8 символів"
    static let err_same_password = "Новий пароль збігається з поточним"
    static let field_category = "Оберіть категорію"
    static let field_address = "Вкажіть місто й адресу"
    static let field_location = "Оберіть адресу з підказок або точку на мапі"
    static func field_capacity(_ a0: String, _ a1: String) -> String { "Кількість місць — від \(a0) до \(a1)" }
    static let field_starts_at = "Початок — дата й час у майбутньому"
    static let field_ends_at = "Кінець — пізніше за початок"
    static let field_time_zone = "Не вдалося визначити часовий пояс. Оберіть точку на мапі ще раз"
    static func field_image_url(_ a0: String) -> String { "Фото — JPEG, PNG або WebP до \(a0) МБ" }
    static func description_counter_min(_ a0: String, _ a1: String) -> String { "\(a0) / щонайменше \(a1)" }
    static func description_counter(_ a0: String, _ a1: String) -> String { "\(a0) / \(a1)" }
    static let msg_joined_event = "Ви приєдналися до події"
    static let msg_joined_waitlist = "Ви в черзі. Місце звільниться — додамо вас автоматично"
    static let msg_signed_in = "Ви увійшли"
    static let msg_event_published = "Подію опубліковано"
    static let msg_changes_saved = "Зміни збережено"
    static let msg_photo_added = "Фото додано"
    static let msg_recovery_sent = "Якщо профіль із цією поштою існує, лист для відновлення вже надіслано"
    static let msg_password_changed = "Пароль змінено"
    static let msg_set_new_password = "Вкажіть новий пароль у профілі"
    static let msg_email_confirmed = "Email підтверджено"
    static let msg_zoom_in = "Збільшіть масштаб мапи, щоб побачити всі події в цій області"
    static let msg_pick_afisha_event = "Оберіть подію й натисніть «Хочу піти з компанією»"
    static let you_organize = "Ви організатор"
    static func listing_badge(_ a0: String) -> String { "Афіша · \(a0)" }
    static func organizer_badge(_ a0: String) -> String { "Організатор · \(a0)" }
    static let listing_tickets = "Купити квиток"
    static let listing_read_more = "Читати повністю на джерелі"
    static let listing_price_label = "Квитки"
    static let promo_label = "Промокод"
    static let promo_copied = "Скопійовано, вставте на сайті квитків"
    static func listing_price_from(_ a0: String) -> String { "від \(a0) ₴" }
    static let listing_free = "Безкоштовно"
    static let listing_price_unknown = "Ціну вкаже джерело"
    static let listing_hint_no_link = "Подія з афіші. Ми лише показуємо її."
    static let listing_claim = "Це ваша подія? Напишіть нам: перенесемо її у ваш кабінет або приберемо того ж дня."
    static let listing_claim_action = "Написати"
    static let listing_announcement = "Анонс в Instagram"
    static func listing_claim_subject(_ a0: String) -> String { "Моя подія в «Поряд»: \(a0)" }
    static let listing_open_entry = "Вільний вхід, без запису"
    static let state_postponed = "Відкладено"
    static let state_moved = "Перенесено"
    static let state_unknown = "Не знайшли в продажу"
    static let state_postponed_summary = "Відкладено, нової дати ще нема"
    static let state_cancelled_hint = "Продавець позначив подію скасованою. Квиток повертають там, де купували."
    static let state_postponed_hint = "Нової дати ще нема. Квиток повертають там, де купували, або тримають до нової дати."
    static func state_moved_hint(_ a0: String) -> String { "Було \(a0). Якщо нова дата не підходить, квиток повертають там, де купували." }
    static let state_unknown_hint = "Жоден продавець більше не продає квитки на цю дату. Можливо, подію скасували чи перенесли — перевірте у продавця."
    static func seller_reported_cancelled(_ a0: String) -> String { "Один із продавців, \(a0), повідомив про скасування. Інші ще продають квитки — перевірте, перш ніж іти." }
    static func seller_reported_postponed(_ a0: String) -> String { "Один із продавців, \(a0), повідомив про відкладення. Інші ще продають квитки — перевірте, перш ніж іти." }
    static func checked_today(_ a0: String) -> String { "Перевірено сьогодні о \(a0)" }
    static func checked_yesterday(_ a0: String) -> String { "Перевірено вчора о \(a0)" }
    static func checked_date(_ a0: String) -> String { "Перевірено \(a0)" }
    static let sellers_refund_title = "Якщо купили квиток"
    static let bought_prompt = "Купили квиток?"
    static let bought_prompt_hint = "Додайте PDF чи фото: покажемо на вході й стежитимемо за змінами"
    static let bought_prompt_save = "Зберегти"
    static func meet_decision_ask(_ a0: String, _ a1: String, _ a2: String) -> String { "Подію перенесли на \(a0). Ваш збір о \(a1) — перенести на \(a2)?" }
    static func meet_decision_wait(_ a0: String) -> String { "Подію перенесли на \(a0). Організатор вирішує, о котрій тепер збір." }
    static func meet_decision_deadline(_ a0: String, _ a1: String) -> String { "Не вирішите до \(a0) — перенесемо на \(a1) самі." }
    static func meet_move_to(_ a0: String) -> String { "Перенести на \(a0)" }
    static let meet_other_time = "Інший час"
    static let meet_cancel = "Скасувати збір"
    static let meet_change = "Змінити час збору"
    static let meet_sheet_title = "Час збору"
    static let meet_sheet_body = "Не пізніше початку й не раніше ніж за 3 години до нього. Учасники отримають сповіщення."
    static let meet_sheet_save = "Перенести збір"
    static let link_unavailable = "Немає застосунку, щоб відкрити посилання"
    static let nothing_found = "Нічого не знайшлося"
    static let nothing_found_hint = "Спробуйте інше слово або зніміть фільтри."
    static let address_placeholder = "Вулиця, будинок або назва закладу"
    static let address_or_map = "Знайдіть адресу або вкажіть точку на мапі"
    static let address_point_set = "Точку зустрічі позначено"
    static let choose_point = "Обрати точку на мапі"
    static let change_point = "Змінити точку"
    static let choose_point_title = "Точка зустрічі"
    static let choose_point_hint = "Рухайте мапу — точка лишається в центрі"
    static let point_searching = "Шукаємо адресу…"
    static let zoom_in = "Наблизити"
    static let zoom_out = "Віддалити"
    static let description_placeholder = "Кілька речень про подію"
    static let err_objectionable = "Текст містить слова, які ми не публікуємо. Перепишіть, будь ласка."
    static let err_link_expired = "Посилання застаріло або вже використане. Запросіть новий лист на цьому пристрої"
    static let err_invalid_code = "Код не підійшов або застарів. Надішліть новий"
    static let err_link_other_device = "Відкрийте посилання з листа на тому самому пристрої, де ви реєструвались або запитували відновлення."
    static let profile_edit = "Редагувати профіль"
    static let profile_name = "Імʼя"
    static let profile_bio = "Про себе"
    static let profile_bio_hint = "Кілька слів для організаторів і учасників: чим займаєтесь, що любите. До 300 знаків."
    static let profile_photo_add = "Додати фото"
    static let profile_photo_change = "Змінити фото"
    static let profile_photo_remove = "Видалити фото"
    static let profile_photo_hint = "Фото й «Про себе» бачать організатори та учасники спільних подій."
    static let profile_save = "Зберегти"
    static func profile_member_since(_ a0: String) -> String { "На «Поряд» з \(a0)" }
    static let person_unavailable = "Профіль недоступний"
    static let person_unavailable_hint = "Людина приховала профіль від вас або його обмежила модерація."
    static let person_request = "Хоче приєднатися до вашої події"
    static let person_you = "Це ви"
    static let person_block = "Заблокувати"
    static let person_block_confirm = "Точно заблокувати"
    static let report_person_title = "Поскаржитись на людину"
    static let attendees_show_all = "Показати всіх"
    static let expanded = "Розгорнуто"
    static let collapsed = "Згорнуто"
    static func person_open(_ a0: String) -> String { "Відкрити профіль: \(a0)" }
    static let tab_going = "Іду"
    static let section_today = "Сьогодні"
    static let section_next = "Далі"
    static let section_nearest = "Найближча"
    static let section_past = "Минулі"
    static let section_this_week = "Цього тижня"
    static let section_later = "Пізніше"
    static func show_all_past(_ a0: String) -> String { "Показати всі · \(a0)" }
    static let rate_action = "Оцінити"
    static func my_score(_ a0: String) -> String { "Ваша оцінка ★ \(a0)" }
    static let chat_short = "Чат"
    static func chat_short_unread(_ a0: String) -> String { "Чат · \(a0)" }
    static let participants = "Учасники"
    static func countdown_minutes(_ a0: String) -> String { "через \(a0) хв" }
    static func countdown_hours(_ a0: String) -> String { "через \(a0) год" }
    static func until_clock(_ a0: String) -> String { "за \(a0)" }
    static func until_hours(_ a0: String, _ a1: String) -> String { "за \(a0) год \(a1) хв" }
    static func seats_sentence(_ a0: String, _ a1: String) -> String { "Зайнято \(a0) з \(a1)" }
    static func seats_sentence_queue(_ a0: String, _ a1: String, _ a2: String) -> String { "Зайнято \(a0) з \(a1), у черзі \(a2)" }
    static let ready_label = "Готовність квитка"
    static let ready_title = "Назва"
    static let ready_seats = "Місця"
    static func seats_of(_ a0: String) -> String { "з \(a0) місць" }
    static let wants_to_join = "Хоче приєднатись"
    static func wants_to_join_more(_ a0: String) -> String { "Хоче приєднатись · ще \(a0)" }
    static func decline_request_a11y(_ a0: String) -> String { "Відхилити запит: \(a0)" }
    static func saved_this_week(_ a0: String) -> String { "\(a0) цього тижня" }
    static let going_empty_title = "Поки жодних планів"
    static let going_empty_text = "Приєднайтесь до зустрічі поруч — вона зʼявиться тут із часом і маршрутом."
    static let find_nearby = "Знайти подію поруч"
    static let organizing_empty_title = "Ви ще нічого не організували"
    static let organizing_empty_text = "Зберіть людей на настолки, пробіжку чи кіно — посилання буде за хвилину."
    static let saved_empty_title = "Нічого не збережено"
    static let saved_empty_text = "Торкніться закладки на картці події, щоб повернутися до неї пізніше."
    static let follow = "Стежити"
    static let following = "Ви стежите"
    static let follow_place_hint = "Скажемо, коли тут зʼявиться щось нове"
    static let follow_organizer_hint = "Скажемо, коли організатор опублікує нову подію"
    static let rate_follow_title = "Стежити за організатором"
    static let rate_follow_hint = "Скажемо, коли організатор опублікує нову подію"
    static let follows_title = "Ви стежите"
    static func follow_via(_ a0: String) -> String { "Ви стежите · \(a0)" }
    static let radar_hint = "Скажемо, коли будуть нові дати у вашому місті"
    static let radar_ask_title = "За ким стежити?"
    static func radar_elsewhere(_ a0: String) -> String { "Поки не у вашому місті · \(a0)" }
    static let radar_quiet = "Поки нових анонсів нема"
    static let radar_picker_hint = "Хто скоро виступає у вашому місті. Оберіть кількох — скажемо, коли будуть нові дати"
    static func radar_picker_follow(_ a0: String) -> String { "Стежити за \(a0)" }
    static let radar_picker_empty = "Поки в місті нема анонсів артистів"
    static let radar_pick = "Обрати артистів"
    static let radar_search = "Знайти артиста"
    static func radar_search_empty(_ a0: String) -> String { "Не знайшли «\(a0)» серед анонсів" }
    static func a11y_tab_new_follows(_ a0: String) -> String { "\(a0), є нове в підписках" }
    static let follows_hint = "Заклади, організатори й артисти"
    static let follows_subtitle = "Скажемо, коли в них зʼявиться щось нове"
    static let follows_empty_title = "Ви ні за ким не стежите"
    static let follows_empty_hint = "Натисніть «Стежити» на закладі, в організатора чи артиста — і ми скажемо, коли в них зʼявиться щось нове."
    static func follows_place_caption(_ a0: String, _ a1: String) -> String { "\(a0) · \(a1)" }
    static func follows_organizer_caption(_ a0: String) -> String { "Організатор · \(a0)" }
    static let unfollow = "Не стежити"
    static let follow_artist_hint = "Скажемо, коли зʼявиться нова подія"
    static func follows_artist_caption(_ a0: String) -> String { "\(a0)" }
    static func artist_line_host(_ a0: String) -> String { "ведучий \(a0)" }
    static func artist_line_more(_ a0: String, _ a1: String) -> String { "\(a0) та ще \(a1)" }
    static let artist_kind_group = "Гурт"
    static let artist_kind_show = "Шоу"
    static let artist_kind_company = "Трупа"
    static let artist_empty_title = "Поки нічого не заплановано"
    static let artist_empty_hint = "Натисніть «Стежити», і ми скажемо, коли зʼявиться нова подія."
    static let artist_events_title = "Найближчі події"
    static let follow_notification_channel = "Нові події тих, за ким ви стежите"
    static let cancelled_short = "Скасовано"
    static let duration = "Тривалість"
    static let time = "Час"
    static let save_changes = "Зберегти зміни"
    static let try_again = "Спробувати ще раз"
    static let all_categories = "Усі категорії"
    static let ok = "Добре"
    static let city_example = "Київ"
    static let age_max_toggle = "Верхня межа віку"
    static func description_hint(_ a0: String, _ a1: String, _ a2: String) -> String { "Щонайменше \(a0) символів · \(a1)/\(a2)" }
    static let offline_title = "Немає звʼязку"
    static let offline_event_hint = "Відкриємо подію, щойно повернеться мережа."
    static let offline_mine_hint = "Покажемо ваші плани, щойно повернеться мережа."
    static let offline_home_hint = "Покажемо афішу міста, щойно повернеться мережа."
    static let offline_map_hint = "Покажемо події поруч, щойно повернеться мережа."
    static let offline_chat_hint = "Покажемо повідомлення, щойно повернеться мережа."
    static let offline_cached = "Без мережі · показуємо збережене"
    static let event_unavailable_hint = "Її могли скасувати, приховати або видалити."
    static let cancel_event_confirm = "Скасувати цю подію? Учасники бачитимуть її скасованою."
    static let contact_unknown_site = "сторонній сайт"
    static func artist_host(_ a0: String) -> String { "Ведучий \(a0)" }
    static func my_score_change(_ a0: String) -> String { "Ваша оцінка ★ \(a0) · змінити" }
    static func seats_left_short(_ a0: String) -> String { "Лишилось \(a0)" }
    static func gather_goal(_ a0: String) -> String { "Відбудеться, якщо збереться \(a0)" }
    static func gather_progress(_ a0: String, _ a1: String, _ a2: String) -> String { "Вже \(a0) · ще \(a1) до \(a2)" }
    static func gather_progress_empty(_ a0: String, _ a1: String) -> String { "Ще \(a0) до \(a1)" }
    static func gather_joined(_ a0: String) -> String { "Ви в списку. Бракує ще \(a0) — покличте друзів" }
    static let gather_invite = "Покликати друзів"
    static let gather_done = "Набралось — подія відбудеться"
    static func gather_unmet(_ a0: String) -> String { "Не набралось \(a0) людей — подію скасовано" }
    static func gather_card(_ a0: String, _ a1: String) -> String { "Збираємо \(a0)/\(a1)" }
    static func gather_card_empty(_ a0: String) -> String { "Збираємо \(a0)" }
    static let chat_members_hint = "організатор і підтверджені"
    static let block_user_body_chat = "Ви більше не побачите подій і повідомлень цієї людини, а вона — ваших. Скасувати можна у профілі."
    static func new_messages_count(_ a0: String) -> String { "Нових повідомлень: \(a0)" }
    static func nothing_found_city(_ a0: String) -> String { "У місті \(a0) такого поки немає. Пошукайте в усіх містах або спробуйте інше слово." }
    static let scope_everywhere = "усюди"
    static func scope_in_city(_ a0: String) -> String { "у місті \(a0)" }
    static func searching_scope(_ a0: String) -> String { "Шукаємо \(a0)" }
    static func search_scope(_ a0: String) -> String { "Пошук \(a0)" }
    static func area_city(_ a0: String) -> String { "Знайдіть, куди піти у місті \(a0)" }
    static func area_district(_ a0: String) -> String { "Знайдіть, куди піти у \(a0)" }
    static func area_locality(_ a0: String, _ a1: String) -> String { "Знайдіть, куди піти: \(a0) і \(a1) км навколо" }
    static let cities_with_events = "Міста з подіями"
    static let city_search_prompt = "Місто у світі"
    static let find_city = "Знайти місто"
    static let location_title = "Геолокація"
    static let location_denied_hint = "Геолокація недоступна. Ви можете знайти місто вручну."
    static let location_failed_hint = "Не вдалося визначити місце. Скористайтеся пошуком міста."
    static let reminders_note = "Нагадування за годину до ваших подій і тих, куди йдете, напередодні о 18:00 — про збережені, і нові запити на участь."
    static let delete_account_password_hint = "Для підтвердження введіть пароль"
    static let profile_events_hint = "Ваші створені, збережені та заплановані події — у вкладці «Мої події»."
    static let auth_guest_note = "Події можна переглядати без входу. Для участі потрібен профіль."
    static let auth_reason_join = "Щоб приєднатися, потрібен профіль: організатор бачить, хто прийде."
    static let auth_reason_follow = "Щоб стежити, потрібен профіль: скажемо, коли зʼявиться нове."
    static let auth_reason_company = "Щоб шукати компанію, потрібен профіль: так інші бачать, з ким ідуть."
    static func provider_sign_in_failed(_ a0: String) -> String { "Не вдалося увійти через \(a0). Спробуйте ще раз або увійдіть поштою." }
    static let photo_read_failed = "Не вдалося прочитати фото"
    static let photo_too_large = "Оберіть фото до 5 МБ"
    static let photo_upload_failed = "Не вдалося завантажити фото"
    static let you = "Ви"
    static let rate_app_subtitle_ios = "Відгук в App Store допомагає нам рости"
    static let notifications_denied_ios = "Дозвольте сповіщення в налаштуваннях iOS."
    static let apple_sign_in_failed = "Apple не підтвердив вхід. Спробуйте ще раз."
    static let delete_account_apple = "Підтвердити через Apple і видалити"
    static let a11y_search_events = "Пошук подій"
    static func a11y_attendees_count(_ a0: String) -> String { "Учасників: \(a0)" }
    static let a11y_collapse_dates = "Згорнути вибір дати"
    static let a11y_change_date = "Змінити дату"
    static let a11y_close_notice = "Закрити сповіщення"
    static func a11y_unfollow_name(_ a0: String) -> String { "Не стежити: \(a0)" }
    static func a11y_follow_name(_ a0: String) -> String { "Стежити: \(a0)" }
    static let radar_go = "Поїхати"
    static func a11y_radar_go_name(_ a0: String) -> String { "Поїхати: \(a0)" }
    static let a11y_route_shelter = "Маршрут до укриття"
    static let a11y_change_city = "Змінити місто"
    static let a11y_sheet_full = "Розгорнути список на весь екран"
    static let a11y_sheet_half = "Зменшити список до половини"
    static func a11y_show_list(_ a0: String) -> String { "\(a0). Показати списком" }
    static func a11y_clear_category(_ a0: String) -> String { "Категорія \(a0). Зняти фільтр" }
    static func a11y_clear_district(_ a0: String) -> String { "\(a0). Показати все місто" }
    static func a11y_suggest_district(_ a0: String) -> String { "\(a0). Показати події району" }
    static let a11y_pick_district = "Район. Вибрати район міста"
    static func a11y_city(_ a0: String) -> String { "Місто \(a0)" }
    static func a11y_unread_chats(_ a0: String, _ a1: String) -> String { "\(a0), непрочитаних чатів: \(a1)" }
    static let auth_consent_prefix = "Продовжуючи, ви підтверджуєте, що вам уже є 18, і погоджуєтесь з "
    static let auth_consent_and = " та "
    static let places_title = "Мої місця"
    static let places_hint = "Скажемо про нові зустрічі поруч"
    static let places_intro = "Хтось поруч збере настолки, пробіжку чи компанію на концерт — скажемо одразу. Афіша поруч прийде в дайджесті."
    static let places_empty_title = "Поки жодного місця"
    static let places_empty_hint = "Оберіть свій район чи позначте коло навколо дому"
    static let places_add_district = "Додати район"
    static let places_add_circle = "Позначити на мапі"
    static func places_circle(_ a0: String) -> String { "Коло \(a0)" }
    static let places_point = "Точка на мапі"
    static let places_district = "Район"
    static let places_locality = "Місцевість"
    static func places_remove(_ a0: String) -> String { "Прибрати «\(a0)»" }
    static func places_follow_a11y(_ a0: String) -> String { "Стежити за: \(a0)" }
    static func places_unfollow_a11y(_ a0: String) -> String { "Не стежити за: \(a0)" }
    static let places_circle_title = "Коло навколо точки"
    static let places_circle_hint = "Посуньте мапу: коло йде за центром"
    static let places_circle_save = "Стежити за колом"
    static func places_radius(_ a0: String) -> String { "\(a0) км" }
    static func places_full(_ a0: String) -> String { "Уже \(a0) місць — нове замінить найстаріше" }
    static let onboarding_follow_title = "Про що сказати?"
    static let onboarding_follow_hint = "Коли ваші артисти приїдуть у місто і коли поруч з'явиться зустріч від людей."
    static let onboarding_follow_artists = "Артисти, що гастролюють"
    static let onboarding_follow_places = "Райони"
    static func deck_a11y_card(_ a0: String, _ a1: String, _ a2: String) -> String { "\(a0) з \(a1): \(a2)" }
    static let deck_a11y_done = "Тиждень переглянуто"
    static let wallet_finding_code = "Шукаємо код квитка…"
    static let company_cancel_a11y = "Скасувати пошук компанії"
    static let company_open_a11y = "Відкрити компанію"
    static let auth_code_send = "Надіслати код"
    static func auth_code_sent(_ a0: String) -> String { "Надіслали код на \(a0)." }
    static let auth_code_field = "Код з листа"
    static let auth_code_confirm = "Підтвердити"
    static let auth_code_resend = "Надіслати ще раз"
    static func auth_code_resend_in(_ a0: String) -> String { "Надіслати ще раз через \(a0) с" }
    static let auth_code_other_email = "Інша пошта"
    static let auth_password_link = "Увійти з паролем"
    static let more_actions = "Ще дії"
    static let adult_confirm = "Мені вже є 18"
    static let adult_confirm_hint = "«Поряд» — для повнолітніх. Дату народження спитаємо лише для подій з віковими межами."
    static let auth_adult_subtitle = "Підтвердьте, що вам уже є 18."
    static let age_date_title = "Подія з віковими межами"
    static let age_date_body = "Організатор обмежив вік, тож тут потрібна дата народження. Її ніхто не побачить."
    static let age_date_continue = "Зберегти й записатися"
    static let auth_subtitle_publish = "Увійдіть, щоб опублікувати. Чернетку збережено."
    static let announce_title = "Є готовий анонс?"
    static let announce_subtitle = "Вставте текст — заповнимо назву, опис, дату й місце"
    static let announce_filling = "Заповнюємо…"
    static func announce_filled(_ a0: String) -> String { "Заповнили з анонсу: \(a0). Перевірте поля нижче." }
    static let announce_other = "Інший текст"
    static let announce_paste = "Вставити"
    static let announce_clipboard_empty = "У буфері нема тексту. Скопіюйте анонс і натисніть «Вставити»."
    static let announce_failed = "Не вдалося розібрати анонс. Текст уже в описі — допишіть назву."
    static let announce_limited = "Забагато анонсів за годину. Текст уже в описі — допишіть назву."
    static let announce_part_title = "назву"
    static let announce_part_description = "опис"
    static let announce_part_category = "жанр"
    static let announce_part_date = "дату"
    static let announce_part_place = "місце"
    static let announce_part_capacity = "кількість місць"
    static let announce_part_age = "вік"
    static let announce_part_contact = "чат"
    static let media_title = "Фото й відео"
    static let media_hint = "До 5 фото чи відео. Перше стане обкладинкою."
    static let media_add_a11y = "Додати фото чи відео"
    static let media_remove_a11y = "Прибрати"
    static let media_cover = "Обкладинка"
    static let media_video_trimmed = "Перші 30 секунд"
    static let media_compressing = "Стискаємо відео…"
    static let media_not_added = "Не вдалося додати цей файл"
    static func media_uploading(_ a0: String, _ a1: String) -> String { "Завантажуємо \(a0) з \(a1)" }
    static let media_play_a11y = "Відтворити відео"
    static let repeat_event = "Повторити"
    static let threads_post = "Пост для Threads"
    static let threads_copied = "Текст скопійовано"
    static let share_promote = "Поширити анонс"
    static let share_friend = "Поділитися з другом"
    static let publishing_caption = "Публікуємо подію…"
    static let published_title = "Подію створено"
    static let published_copy_link = "Скопіювати посилання"
    static let published_link_copied = "Посилання скопійовано"
    static let published_calendar = "Додати в календар"
    static let published_next = "Записи й заявки прийдуть сповіщенням, а список — у «Моїх подіях»."
    static let published_done = "Готово"
    static let published_cabinet = "Ведете події регулярно? Є кабінет на сайті"
    static let confirm_age_adult_action = "Підтвердити"
    static let media_make_cover_a11y = "Зробити обкладинкою"
    static let entry_label = "Вхід"
    static let entry_free = "Безкоштовно"
    static let entry_paid = "Платно"
    static let price_label = "Ціна, ₴"
    static let price_placeholder = "Наприклад, 300"
    static let pay_when_label = "Коли платять"
    static let pay_when_meeting = "На зустрічі"
    static let pay_when_prepay = "Передоплата"
    static let pay_when_meeting_hint = "Учасники платять вам на місці."
    static let pay_when_prepay_hint = "Як і коли платити, ви пишете учасникам самі — у чаті учасників чи особисто."
    static let price_at_meeting = "Оплата на зустрічі"
    static let price_prepay = "Передоплата"
    static let price_online = "Оплата онлайн"
    static let price_hint_online = "Оплата онлайн: людина подає заявку, а реквізити ви надсилаєте їй у розмові. Спосіб оплати змінюють у кабінеті на сайті."
    static func price_value(_ a0: String) -> String { "\(a0) ₴" }
    static let price_fact = "Вхід"
    static let pay_info_a11y = "Як платити"
    static let price_pay_hint = "Платите організатору на зустрічі. «Поряд» не приймає оплату й не відповідає за неї."
    static let price_prepay_hint = "Організатор попросить заплатити заздалегідь і сам напише, як і коли. «Поряд» не приймає оплату й не відповідає за неї."
    static let price_pay_online_hint = "Оплата онлайн організатору. «Поряд» не приймає оплату й не відповідає за неї."
    static let err_price = "Ціна — від 1 до 100 000 ₴"
    static let create_choice_title = "Куди збираємо компанію?"
    static let create_choice_afisha = "На подію з афіші"
    static let create_choice_afisha_hint = "Оберіть концерт чи виставу й натисніть «Хочу піти з компанією»"
    static let create_choice_own = "Своя зустріч"
    static let create_choice_own_hint = "Кіно, настолки, прогулянка чи кава — посилання за хвилину"
    static let quick_people = "Скільки людей?"
    static let quick_title_placeholder = "Назва або шаблон нижче"
    static let template_cinema = "Кіно"
    static let template_board_games = "Настолки"
    static let template_walk = "Прогулянка"
    static let template_coffee = "Кава"
    static let template_workshop = "Майстер-клас"
    static let quick_about_default = "Збираємо невелику компанію. Приєднуйтесь!"
    static let quick_about_cinema = "Йдемо в кіно невеликою компанією. Приєднуйтесь!"
    static let quick_about_board_games = "Граємо в настолки невеликою компанією. Приєднуйтесь!"
    static let quick_about_walk = "Гуляємо невеликою компанією. Приєднуйтесь!"
    static let quick_about_coffee = "Кава й розмова в невеликій компанії. Приєднуйтесь!"
    static let quick_about_workshop = "Невеликий майстер-клас: вчимося й робимо разом. Приєднуйтесь!"
    static let quick_about_sport = "Тренуємось невеликою компанією. Приєднуйтесь!"
    static func quick_about_hint(_ a0: String) -> String { "Можна не писати — тоді в події буде: «\(a0)»" }
    static let quick_saturday = "Субота"
    static let quick_sunday = "Неділя"
    static let quick_other_date = "Інша дата"
    static let quick_seats_less = "Менше місць"
    static let quick_seats_more = "Більше місць"
    static let quick_more = "Ще"
    static let quick_more_hint = "Опис, фото, жанр, тривалість, вхід, вік, чат"
    static let quick_large_hint = "Для великих подій зручніше кабінет"
    static let quick_open_cabinet = "Відкрити кабінет"
    static let quick_full_settings = "Повні налаштування — в кабінеті"
    static let until_started = "йде зараз"
    static let detail_who_goes = "Хто йде"
    static func detail_seats_line(_ a0: String, _ a1: String) -> String { "\(a0) з \(a1) місць" }
    static let detail_seats_queue_next = "далі черга"
    static let detail_bar_yours = "Місце ваше"
    static let home_world_afisha = "Афіша"
    static let home_day_when_today = "сьогодні"
    static let home_day_when_tomorrow = "завтра"
    static let home_day_when_weekend = "на вихідних"
    static let home_day_all_today = "Уся афіша дня"
    static let home_day_all_tomorrow = "Уся афіша завтра"
    static let home_day_all_weekend = "Уся афіша вихідних"
    static let home_people_title = "Зустрічі збирають самі люди"
    static let home_people_gather = "Зібрати своїх"
    static let home_fan_kind_run = "Пробіжка"
    static let home_fan_kind_sketch = "Скетчинг"
    static let home_fan_kind_jam = "Джем"
    static let home_fan_kind_picnic = "Пікнік"
    static let home_fan_games = "Настолки в пʼятницю"
    static let home_fan_run = "Пробіжка й кава після"
    static let home_fan_sketch = "Скетчинг у кавʼярні"
    static let home_fan_jam = "Джем-сейшн у підвалі"
    static let home_fan_picnic = "Пікнік на схилах"
    static func home_fan_yours(_ a0: String) -> String { "Ваша зустріч · \(a0)" }
    static func home_fan_queue(_ a0: String, _ a1: String, _ a2: String) -> String { "\(a0) з \(a1) · \(a2) в черзі" }
    static let map_3d = "Обʼємна мапа"
    static let map_catch = "Встигнути з"
    static let map_catch_now = "зараз"
    static func map_catch_from(_ a0: String) -> String { "з \(a0)" }
    static let home_day_chip_free = "Безкоштовні"
    static let detail_go = "Іду"
    static let detail_bar_reminder = "Нагадаємо за годину до початку"
    static let detail_saved_toast = "Збережено в «Мої події»"
    static let detail_unsaved_toast = "Прибрали зі збережених"
    static let detail_chat = "Чат зустрічі"
    static let onboarding_live_slogan = "Куди піти.\nЩо затіяти."
    static let onboarding_live_body = "Тут концерти сусідять із настолками на шістьох, які хтось зібрав сам. Скажіть, що вам до душі, і це буде нагорі. Відповіді лишаються на телефоні."
    static let onboarding_city_title = "Де шукаємо?"
    static let onboarding_city_body = "Афіша, райони й зустрічі — вашого міста. Вистачить приблизного місця."
    static let onboarding_city_denied = "Геолокацію не дозволено. Місто — зі списку."
    static let onboarding_city_failed = "Не вийшло визначити. Місто — зі списку."
    static let onboarding_city_locate = "Визначити, де я"
    static let onboarding_city_locating = "Шукаємо…"
    static let onboarding_city_pick = "Обрати місто"
    static let onboarding_city_other = "Інше місто"
    static let onboarding_city_yours = "Ваше місто"
    static let onboarding_city_search = "Назва міста"
    static let onboarding_fan_concert = "Концерт"
    static let onboarding_fan_exhibition = "Виставка"
    static func onboarding_picked(_ a0: String) -> String { "Обрано \(a0)" }
    static let onboarding_picked_none = "Ще нічого не обрано"
    static func onboarding_following(_ a0: String) -> String { "Стежите: \(a0)" }
    static let onboarding_purpose_title = "Що вас сюди привело?"
    static let onboarding_purpose_hint = "Від цього залежить, з чого почнемо. Афіша міста буде у кожного."
    static let onboarding_purpose_find = "Шукаю, куди піти"
    static let onboarding_purpose_find_hint = "Афіша міста й зустрічі від людей"
    static let onboarding_purpose_first = "Хочу вперше зібрати своїх"
    static let onboarding_purpose_first_hint = "Почнемо з малого"
    static let onboarding_purpose_host = "Вже збираю людей"
    static let onboarding_purpose_host_hint = "Настолки, пробіжки, клуби за інтересами"
    static let onboarding_purpose_organize = "Організовую події"
    static let onboarding_purpose_organize_hint = "Заклад, клуб чи артист"
    static let onboarding_kind_first_title = "Що хочете зібрати?"
    static let onboarding_kind_first_hint = "Будь-яку зустріч. Шаблон лише для старту — решту допишете самі."
    static let onboarding_kind_host_title = "Що ви збираєте?"
    static let onboarding_kind_host_hint = "Одне чи кілька — шаблони будуть під рукою."
    static let onboarding_small_title = "Почнімо з малого"
    static let onboarding_small_hint = "Перша зустріч не мусить бути великою. Ось що вирішуєте ви."
    static let onboarding_small_seats = "Місць"
    static let onboarding_small_hidden = "Адресу бачать лише ті, хто записався"
    static let onboarding_small_approve = "Кожного, хто хоче прийти, схвалюєте ви"
    static let onboarding_small_cancel = "Передумаєте — скасуйте, ми попередимо всіх, хто записався."
    static let onboarding_small_after = "після запису"
    static let onboarding_small_badge = "Схвалюєте"
    static let onboarding_small_when = "пт 19:00"
    static let onboarding_small_address = "вул. Ярославська, 12"
    static let onboarding_often_title = "Як часто збираєте?"
    static let onboarding_often_hint = "Під це підлаштуємо інструменти."
    static let onboarding_often_once = "Разово"
    static let onboarding_often_monthly = "Щомісяця"
    static let onboarding_often_weekly = "Щотижня"
    static let onboarding_tool_series = "Серія на 12 дат — у кабінеті на poriad.app"
    static let onboarding_tool_queue = "Місця скінчились — далі черга"
    static let onboarding_tool_link = "Запис за посиланням, навіть без застосунку"
    static let onboarding_tool_chat = "Чат зустрічі для всіх, хто йде"
    static let onboarding_tools_title = "Ви робите подію. Решта на нас."
    static let onboarding_who_venue = "Заклад"
    static let onboarding_who_club = "Клуб"
    static let onboarding_who_artist = "Артист"
    static let onboarding_tool_announce = "Анонс з Instagram — подія за хвилину"
    static let onboarding_tool_scenes = "Вільні вечори закладу — заявки від артистів і клубів"
    static let onboarding_tool_venue_followers = "Хто стежить за закладом, дізнається першим"
    static let onboarding_tool_club_series = "Серія на 12 дат замість дванадцяти постів"
    static let onboarding_tool_club_list = "Один список і черга замість «+» у директі"
    static let onboarding_tool_artist_followers = "Хто стежить за вами, дізнається про нову дату"
    static let onboarding_tools_cabinet = "Кабінет організатора — на poriad.app, з компʼютера зручніше."
    static let onboarding_demo_venue_post = "Джазовий вечір у «Рамці» в суботу о 20:00, вхід 200 ₴. Столики — у директ"
    static let onboarding_demo_venue_title = "Джазовий вечір"
    static let onboarding_demo_venue_when = "сб 20:00 · 200 ₴"
    static let onboarding_demo_venue_place = "Кавʼярня «Рамка»"
    static let onboarding_demo_club_post = "Квіз щопʼятниці о 19:00! Команди до 6 людей, пишіть «+» у коментарях"
    static let onboarding_demo_club_title = "Квіз щопʼятниці"
    static let onboarding_demo_club_when = "пт 19:00 · 12 дат"
    static let onboarding_demo_club_place = "Клуб «Сова»"
    static let onboarding_demo_artist_post = "Акустичний концерт у Львові 24.01! Квитки за посиланням у профілі"
    static let onboarding_demo_artist_title = "Акустичний концерт"
    static let onboarding_demo_artist_when = "сб 24.01 · Львів"
    static let onboarding_demo_artist_place = "Арт-простір «Дзиґа»"
    static let onboarding_push_title = "Застосунок пише першим"
    static let onboarding_push_find = "Щотижня — куди піти. А ще за годину до початку, коли подію перенесли, коли ваш артист приїде в місто."
    static let onboarding_push_host = "Хтось записався, хтось просить прийти, хтось написав у чат зустрічі."
    static let onboarding_push_organize = "Нові записи й заявки, повідомлення в чаті події — щойно вони зʼявляються."
    static let onboarding_push_enable = "Увімкнути сповіщення"
    static let onboarding_push_now = "зараз"
    static let onboarding_push_tag_soon = "За годину"
    static let onboarding_push_tag_change = "Зміни"
    static let onboarding_push_tag_follow = "Стежите"
    static let onboarding_push_tag_near = "Поруч"
    static let onboarding_push_tag_join = "Запис"
    static let onboarding_push_tag_request = "Заявка"
    static let onboarding_push_tag_chat = "Чат"
    static let onboarding_push_soon = "Початок за годину"
    static let onboarding_push_moved_title = "Подію перенесли"
    static let onboarding_push_moved = "«Скетчинг у кавʼярні» тепер у неділю о 13:00"
    static func onboarding_push_artist(_ a0: String, _ a1: String) -> String { "\(a0) — нова дата \(a1)" }
    static func onboarding_push_artist_near(_ a0: String) -> String { "\(a0) — нова дата поруч" }
    static let onboarding_push_artist_when = "14 лютого · 19:00"
    static let onboarding_push_near_title = "Нова зустріч поруч"
    static let onboarding_push_near = "«Настолки в пʼятницю» · 19:00"
    static func onboarding_push_near_in(_ a0: String) -> String { "«Настолки в пʼятницю» · \(a0) · 19:00" }
    static func onboarding_push_joined(_ a0: String) -> String { "\(a0) приєднується до події" }
    static func onboarding_push_asks(_ a0: String) -> String { "\(a0) просить приєднатися" }
    static func onboarding_push_chat(_ a0: String, _ a1: String) -> String { "\(a0): «\(a1)»" }
    static let onboarding_demo_name_joined = "Марта"
    static let onboarding_demo_name_asks = "Андрій"
    static let onboarding_demo_name_chat = "Оля"
    static let onboarding_demo_chat = "Візьму ще одну гру"
    static let create_editor_title = "Нова зустріч"
    static let create_ticket_title_blank = "Назва зустрічі"
    static let create_ticket_place_blank = "Місце ще не обрано"
    static let create_ticket_free = "вхід вільний"
    static let create_template_own = "Своя"
    static let create_template_own_meta = "будь-яка назва"
    static func create_template_meta(_ a0: String, _ a1: String) -> String { "до \(a0) · \(a1) год" }
    static let create_published_title = "Квиток на місці"
    static let create_published_stamp = "Опубліковано"
    static let mine_you_gather = "ви збираєте"
    static let mine_wallet_tag = "квиток у гаманці"
    static let mine_write_all = "Написати всім"
    static let mine_link = "Посилання"
    static func mine_wants(_ a0: String) -> String { "\(a0) хоче піти" }
    static func mine_taken(_ a0: String, _ a1: String) -> String { "\(a0) з \(a1)" }
    static func mine_seats_full(_ a0: String, _ a1: String) -> String { "\(a0) з \(a1) · повно" }
    static func mine_seats_queue(_ a0: String, _ a1: String, _ a2: String) -> String { "\(a0) з \(a1) · \(a2) у черзі" }
    static let onboarding_push_later = "Не зараз"
    static let orgdetail_wants = "хоче піти"
    static let orgdetail_details = "Деталі"
    static func orgdetail_ratings_of(_ a0: String) -> String { "з 5 · оцінок: \(a0)" }
    static func orgdetail_faces_more(_ a0: String, _ a1: String) -> String { "\(a0) і ще \(a1)" }
    static let pass_guest_title = "Ваш пропуск"
    static let pass_guest_body = "Корінці подій, жанри й штампи збираються тут."
    static let pass_level = "Рівень"
    static let pass_level_first = "Перший корінець"
    static let pass_level_regular = "Своя людина"
    static let pass_level_soul = "Душа компанії"
    static let pass_level_legend = "Легенда міста"
    static let pass_tape_first = "Перший рівень — після першої події"
    static let pass_tape_top = "Найвищий рівень"
    static let pass_stubs = "Корінці"
    static let pass_stubs_body = "Кожна подія, на яку ви сходили, лишає корінець."
    static let pass_stubs_empty_body = "Корінці лишають події, на які ви сходили, і квитки з гаманця."
    static let pass_stubs_empty = "Перший корінець ляже сюди після першої події."
    static let pass_stubs_stack = "Стосом"
    static let pass_genres = "Жанри"
    static let pass_stamps = "Штампи"
    static func pass_count_of(_ a0: String, _ a1: String) -> String { "\(a0) / \(a1)" }
    static func pass_next_new(_ a0: String) -> String { "Ще не були: \(a0)" }
    static let pass_next_start = "Почніть з того, що любите"
    static let stamp_first_stub = "Перший корінець"
    static let stamp_early_bird = "Ранній птах"
    static let stamp_night_shift = "Нічна зміна"
    static let stamp_both_days = "Обидва вихідні"
    static let stamp_came_back = "Повернулись"
    static let stamp_five_genres = "Пʼять жанрів"
    static let stamp_honest_word = "Чесне слово"
    static let stamp_gathered = "Своїх зібрали"
    static let stamp_first_stub_need = "Перша подія"
    static let stamp_early_bird_need = "Подія до 11:00"
    static let stamp_night_shift_need = "Подія після 22:00"
    static let stamp_both_days_need = "Субота й неділя одного тижня"
    static let stamp_came_back_need = "Двічі в одне місце"
    static let stamp_five_genres_need = "Пʼять різних жанрів"
    static let stamp_honest_word_need = "Оцініть 3 події"
    static let stamp_gathered_need = "Ваша зустріч, де прийшло троє"
    static func stamp_progress(_ a0: String, _ a1: String) -> String { "\(a0) з \(a1)" }
    static func stamp_got_stub(_ a0: String, _ a1: String) -> String { "\(a0) · \(a1)" }
    static func a11y_stamp_got(_ a0: String, _ a1: String) -> String { "\(a0), отримано: \(a1)" }
    static func a11y_stamp_need(_ a0: String, _ a1: String) -> String { "\(a0), ще ні: \(a1)" }
    static let pass_org_kicker = "Ви збираєте людей"
    static let pass_org_events = "Мої зустрічі"
    static let pass_org_create = "Створити зустріч"
    static let pass_row_interests = "Інтереси"
    static let pass_edit_title = "Так вас бачать"
    static let pass_edit_name_placeholder = "Ваше імʼя"
    static let settings_title = "Налаштування"
    static let settings_signout_title = "Вийти з профілю?"
    static let settings_signout_body = "Корінці, штампи й ваші події чекатимуть, коли увійдете знову."
    static let settings_signout_confirm = "Вийти"
    static let settings_delete_box = "Буде видалено профіль"
    static func settings_version(_ a0: String, _ a1: String) -> String { "«Поряд» \(a0) (\(a1))" }
    static let auth_check_mail = "Перевірте пошту"
    static let auth_password_note = "Для тих, хто колись задав пароль."
    static let auth_reset_body = "Вкажіть пошту профілю — надішлемо лист із посиланням для нового пароля."
    static let auth_sent_title = "Лист уже в дорозі"
    static let auth_name_kicker = "Квиток на імʼя"
    static let auth_name_title = "Ваше імʼя"
    static let auth_name_body = "Так вас побачать організатори й ті, хто йде разом з вами."
    static let auth_name_label = "Як вас підписувати?"
    static let auth_name_hint = "Організатор бачить це імʼя, коли ви записуєтесь."
    static let auth_name_stub = "Новий профіль"
    static func auth_done_title(_ a0: String) -> String { "Вітаємо, \(a0)" }
    static let auth_done_body = "Профіль, корінці й штампи — у вкладці «Профіль»."
    static let org_request_wants = "хоче піти"
    static func org_faces_more(_ a0: String, _ a1: String) -> String { "\(a0) і ще \(a1)" }
    static func org_ratings_of(_ a0: String) -> String { "з 5 · оцінок: \(a0)" }
    static func org_in_queue(_ a0: String) -> String { "у черзі \(a0)" }
    static let org_details = "Деталі"
    static let profile_edit_instagram_placeholder = "@нік"
    static let post_mood_hands = "Зробити руками"
    static let post_mood_laugh = "Посміятись"
    static let post_mood_listen = "Послухати"
    static let post_mood_talk = "Поговорити"
    static let post_mood_play = "Пограти"
    static let post_mood_taste = "Скуштувати"
    static let post_mood_party = "Потусити"
    static let post_mood_move = "Порухатись"
    static let post_mood_walk = "Прогулятись"
    static let post_mood_learn = "Дізнатись нове"
    static let post_mood_see = "Подивитись"
    static let post_mood_kids = "З дітьми"
    static let post_mood_free = "є безкоштовні"
    static func post_mood_nearest(_ a0: String, _ a1: String) -> String { "найближче \(a0), \(a1)" }
    static let post_tab = "Хочу"
    static let post_stamp = "Хочу!"
    static let card_no_about = "Опису поки немає"
    static let card_follow = "Стежити за артистом"
    static let card_company_note = "знайти чи покликати"
    static let card_company_me_too = "і ви теж"
    static let people_names_private = "Імена бачать лише ті, хто йде"
    static func card_until(_ a0: String) -> String { "до \(a0)" }
    static func card_shelter(_ a0: String) -> String { "Укриття за \(a0) м" }
    static func card_metro(_ a0: String) -> String { "Метро за \(a0) м" }
    static func card_curfew(_ a0: String) -> String { "Комендантська з \(a0)" }
    static let card_instead = "Натомість цими днями"
    static let card_refund = "Повернути квиток"
    static let trips_title = "Куди завгодно"
    static let trips_change_home = "Змінити місто виїзду"
    static let trips_home_title = "Звідки їдемо?"
    static let trips_home_hint = "Покажемо події, до яких на вихідні довезе прямий потяг."
    static let trips_no_overnight = "Без ночівлі"
    static let trips_hours = "год"
    static func trips_map_label(_ a0: String, _ a1: String) -> String { "\(a0) · \(a1) год" }
    static func trips_trains(_ a0: String, _ a1: String) -> String { "Туди \(a0) · назад \(a1)" }
    static func trips_ticket_from(_ a0: String) -> String { "квиток від \(a0) ₴" }
    static let trips_ticket_free = "вхід безкоштовний"
    static let trips_empty = "На ці вихідні нічого вартого дороги"
    static func trips_empty_show(_ a0: String) -> String { "Показати \(a0)" }
    static let trips_none = "Поки нічого вартого дороги"
    static let trips_none_hint = "Поїздка зʼявиться тут, щойно подія й потяги зійдуться."
    static let offline_trips_hint = "Покажемо поїздки, щойно повернеться мережа. Збережені чекають у «Моїх»."
    static func trip_no_overnight(_ a0: String, _ a1: String) -> String { "Без ночівлі: туди \(a0), назад \(a1)" }
    static let trip_overnight = "З ночівлею"
    static let trip_out_morning = "зранку"
    static let trip_out_day = "вдень"
    static let trip_out_evening = "увечері"
    static let trip_out_night = "нічним"
    static let trip_back_night = "уночі"
    static let trip_back_saturday = "у суботу"
    static let trip_back_sunday = "у неділю"
    static let trip_back_monday = "у ніч на понеділок"
    static func trip_back(_ a0: String) -> String { "Назад \(a0)" }
    static func trip_train(_ a0: String) -> String { "№\(a0)" }
    static func trip_train_fast(_ a0: String) -> String { "№\(a0) Інтерсіті+" }
    static let trip_sleeps = "спиш у вагоні"
    static func trip_run(_ a0: String, _ a1: String) -> String { "Виїзд \(a0), прибуття \(a1)" }
    static let trip_find = "Знайти на УЗ"
    static func trip_sale_from(_ a0: String) -> String { "Продаж з \(a0)" }
    static func trip_city_time(_ a0: String) -> String { "\(a0) на місто" }
    static let trip_sum_ticket = "Квиток на подію"
    static let trip_sum_trains = "Потяг в обидва боки"
    static let trip_sum_trains_unknown = "ціну покаже УЗ"
    static let trip_sum_ticket_unknown = "ціну покаже продавець"
    static let trip_sum_total = "Разом"
    static func trip_sum_no_stay(_ a0: String) -> String { "\(a0), без житла" }
    static let trip_sum_note = "Точну ціну й місця покаже УЗ"
    static func trip_spares(_ a0: String) -> String { "Ще \(a0) цими вихідними" }
    static let trip_save = "Зберегти поїздку"
    static let trip_save_sale = "Збережіть, і нагадаємо в день, коли відкриють продаж."
    static let trip_remove = "Прибрати поїздку"
    static let trip_saved = "Збережено в «Моїх»."
    static func trip_remind(_ a0: String, _ a1: String) -> String { "Нагадаємо \(a0) о \(a1)." }
    static let trip_remind_thursday = "в четвер"
    static let trip_remind_friday = "в пʼятницю"
    static let trip_remind_saturday = "в суботу"
    static func trip_timetable(_ a0: String) -> String { "Розклад УЗ від \(a0). Перед виїздом перевірте час на сайті УЗ." }
    static func trip_saved_train(_ a0: String) -> String { "Потяг \(a0)." }
    static let trip_broken_cancelled = "Подію скасовано"
    static let trip_broken_postponed = "Подію відкладено, нової дати ще нема"
    static let trip_broken_off_sale = "Не знайшли в продажу. Перевірте в продавця, перш ніж їхати"
    static let trip_broken_moved = "Подію перенесли на інший час"
    static func trip_broken_moved_to(_ a0: String) -> String { "Подію перенесли: тепер \(a0)" }
    static func trip_broken_out(_ a0: String) -> String { "Потяга о \(a0) більше нема в розкладі" }
    static func trip_broken_back(_ a0: String) -> String { "Потяга назад о \(a0) більше нема в розкладі" }
    static let trip_gone = "Ця поїздка вже не складається"
    static let trip_gone_hint = "Подія або потяги змінились."
    static let trip_gone_action = "Куди ще поїхати"
    static let offline_trip_hint = "Покажемо поїздку, щойно повернеться мережа."
    static func reminder_trip(_ a0: String, _ a1: String, _ a2: String) -> String { "Завтра о \(a0) — \(a1). Подія о \(a2). Звірте час на квитку" }
    static func reminder_trip_day(_ a0: String, _ a1: String, _ a2: String, _ a3: String) -> String { "Завтра о \(a0) — \(a1). Подія \(a2) о \(a3). Звірте час на квитку" }
    static func reminder_trip_sale(_ a0: String) -> String { "Потяги \(a0) вже в продажу" }

    // ---- Множини: `one` / `few` / `many` за українським правилом, число підставляється замість %d.
    static func media_failed(_ n: Int) -> String { ukrainianPlural(n, "Не вдалося додати \(n) файл. Спробуйте ще раз у редагуванні.", "Не вдалося додати \(n) файли. Спробуйте ще раз у редагуванні.", "Не вдалося додати \(n) файлів. Спробуйте ще раз у редагуванні.") }
    static func series_more_dates(_ n: Int) -> String { ukrainianPlural(n, "ще \(n) дата", "ще \(n) дати", "ще \(n) дат") }
    static func series_more_showings(_ n: Int) -> String { ukrainianPlural(n, "ще \(n) сеанс", "ще \(n) сеанси", "ще \(n) сеансів") }
    static func collection_events(_ n: Int) -> String { ukrainianPlural(n, "подія", "події", "подій") }
    static func collection_fresh(_ n: Int) -> String { ukrainianPlural(n, "нова подія", "нові події", "нових подій") }
    static func place_upcoming(_ n: Int) -> String { ukrainianPlural(n, "\(n) подія", "\(n) події", "\(n) подій") }
    static func seats_short(_ n: Int) -> String { ukrainianPlural(n, "\(n) місце", "\(n) місця", "\(n) місць") }
    static func home_follows_more_artists(_ n: Int) -> String { ukrainianPlural(n, "та ще \(n) артист", "та ще \(n) артисти", "та ще \(n) артистів") }
    static func chat_members(_ n: Int) -> String { ukrainianPlural(n, "\(n) учасник", "\(n) учасники", "\(n) учасників") }
    static func chat_unread_count(_ n: Int) -> String { ukrainianPlural(n, "\(n) нове", "\(n) нових", "\(n) нових") }
    static func requests_count(_ n: Int) -> String { ukrainianPlural(n, "\(n) запит", "\(n) запити", "\(n) запитів") }
    static func digest_count(_ n: Int) -> String { ukrainianPlural(n, "\(n) подія", "\(n) події", "\(n) подій") }
    static func digest_count_for_you(_ n: Int) -> String { ukrainianPlural(n, "\(n) подія для вас", "\(n) події для вас", "\(n) подій для вас") }
    static func request_notification_body(_ n: Int) -> String { ukrainianPlural(n, "\(n) новий запит на участь. Відкрийте подію, щоб відповісти.", "\(n) нові запити на участь. Відкрийте подію, щоб відповісти.", "\(n) нових запитів на участь. Відкрийте подію, щоб відповісти.") }
    static func tickets_ahead(_ n: Int) -> String { ukrainianPlural(n, "\(n) квиток попереду", "\(n) квитки попереду", "\(n) квитків попереду") }
    static func wallet_count(_ n: Int) -> String { ukrainianPlural(n, "\(n) квиток", "\(n) квитки", "\(n) квитків") }
    static func company_count(_ n: Int) -> String { ukrainianPlural(n, "\(n) людина хоче піти з компанією", "\(n) людини хочуть піти з компанією", "\(n) людей хочуть піти з компанією") }
    static func company_reason(_ n: Int) -> String { ukrainianPlural(n, "\(n) шукає компанію", "\(n) шукають компанію", "\(n) шукають компанію") }
    static func field_title(_ n: Int) -> String { ukrainianPlural(n, "Назва — щонайменше \(n) символ", "Назва — щонайменше \(n) символи", "Назва — щонайменше \(n) символів") }
    static func field_description(_ n: Int) -> String { ukrainianPlural(n, "Опис — щонайменше \(n) символ", "Опис — щонайменше \(n) символи", "Опис — щонайменше \(n) символів") }
    static func until_days(_ n: Int) -> String { ukrainianPlural(n, "за \(n) день", "за \(n) дні", "за \(n) днів") }
    static func going_ahead(_ n: Int) -> String { ukrainianPlural(n, "\(n) план попереду", "\(n) плани попереду", "\(n) планів попереду") }
    static func awaiting_reply(_ n: Int) -> String { ukrainianPlural(n, "\(n) чекає відповіді", "\(n) чекають відповіді", "\(n) чекають відповіді") }
    static func organizing_ahead(_ n: Int) -> String { ukrainianPlural(n, "\(n) подія попереду", "\(n) події попереду", "\(n) подій попереду") }
    static func join_requests(_ n: Int) -> String { ukrainianPlural(n, "\(n) запит на участь", "\(n) запити на участь", "\(n) запитів на участь") }
    static func saved_ahead(_ n: Int) -> String { ukrainianPlural(n, "\(n) збережена", "\(n) збережені", "\(n) збережених") }
    static func profile_organized(_ n: Int) -> String { ukrainianPlural(n, "подію організовано", "події організовано", "подій організовано") }
    static func profile_attended(_ n: Int) -> String { ukrainianPlural(n, "подію відвідано", "події відвідано", "подій відвідано") }
    static func follows_new(_ n: Int) -> String { ukrainianPlural(n, "\(n) нова", "\(n) нові", "\(n) нових") }
    static func show_events(_ n: Int) -> String { ukrainianPlural(n, "Показати \(n) подію", "Показати \(n) події", "Показати \(n) подій") }
    static func category_events(_ n: Int) -> String { ukrainianPlural(n, "\(n) подія", "\(n) події", "\(n) подій") }
    static func chat_new_messages(_ n: Int) -> String { ukrainianPlural(n, "\(n) нове повідомлення", "\(n) нових повідомлення", "\(n) нових повідомлень") }
    static func editor_audience(_ n: Int) -> String { ukrainianPlural(n, "Анонс отримає \(n) людина поруч", "Анонс отримають \(n) людини поруч", "Анонс отримають \(n) людей поруч") }
    static func detail_seats_free(_ n: Int) -> String { ukrainianPlural(n, "ще \(n) вільне", "ще \(n) вільні", "ще \(n) вільних") }
    static func detail_seats_outside(_ n: Int) -> String { ukrainianPlural(n, "\(n) місце — записані не через «Поряд»", "\(n) місця — записані не через «Поряд»", "\(n) місць — записані не через «Поряд»") }
    static func home_day_events(_ n: Int) -> String { ukrainianPlural(n, "подія", "події", "подій") }
    static func home_fan_free(_ n: Int) -> String { ukrainianPlural(n, "Вільно \(n) місце", "Вільно \(n) місця", "Вільно \(n) місць") }
    static func home_people_count(_ n: Int) -> String { ukrainianPlural(n, "зустріч у місті\nзбирають зараз", "зустрічі в місті\nзбирають зараз", "зустрічей у місті\nзбирають зараз") }
    static func home_people_left(_ n: Int) -> String { ukrainianPlural(n, "Ще \(n) місце", "Ще \(n) місця", "Ще \(n) місць") }
    static func home_day_free(_ n: Int) -> String { ukrainianPlural(n, "безкоштовна", "безкоштовні", "безкоштовних") }
    static func detail_bar_free(_ n: Int, _ a1: String) -> String { ukrainianPlural(n, "Ще \(n) вільне з \(a1)", "Ще \(n) вільні з \(a1)", "Ще \(n) вільних з \(a1)") }
    static func onboarding_minutes_ago(_ n: Int) -> String { ukrainianPlural(n, "\(n) хв тому", "\(n) хв тому", "\(n) хв тому") }
    static func create_ticket_seats(_ n: Int) -> String { ukrainianPlural(n, "\(n) місце", "\(n) місця", "\(n) місць") }
    static func pass_tape_next(_ n: Int, _ a0: String) -> String { ukrainianPlural(n, "До «\(a0)» — ще \(n) корінець", "До «\(a0)» — ще \(n) корінці", "До «\(a0)» — ще \(n) корінців") }
    static func a11y_pass_stubs_spread(_ n: Int) -> String { ukrainianPlural(n, "\(n) корінець, розкласти", "\(n) корінці, розкласти", "\(n) корінців, розкласти") }
    static func stamp_got_place(_ n: Int, _ a0: String) -> String { ukrainianPlural(n, "«\(a0)» · \(n) раз", "«\(a0)» · \(n) рази", "«\(a0)» · \(n) разів") }
    static func stamp_got_genres(_ n: Int) -> String { ukrainianPlural(n, "\(n) жанр уже", "\(n) жанри вже", "\(n) жанрів уже") }
    static func stamp_got_ratings(_ n: Int) -> String { ukrainianPlural(n, "\(n) оцінка", "\(n) оцінки", "\(n) оцінок") }
    static func stamp_got_people(_ n: Int, _ a0: String) -> String { ukrainianPlural(n, "«\(a0)» · \(n) людина", "«\(a0)» · \(n) людини", "«\(a0)» · \(n) людей") }
    static func pass_org_came(_ n: Int) -> String { ukrainianPlural(n, "людина прийшла", "людини прийшли", "людей прийшли") }
    static func pass_org_held(_ n: Int) -> String { ukrainianPlural(n, "зустріч", "зустрічі", "зустрічей") }
    static func pass_org_followers(_ n: Int) -> String { ukrainianPlural(n, "стежить за вами", "стежать за вами", "стежать за вами") }
    static func settings_blocked_count(_ n: Int) -> String { ukrainianPlural(n, "\(n) людина", "\(n) людини", "\(n) людей") }
    static func home_posts_count(_ n: Int) -> String { ukrainianPlural(n, "анонс\nвід закладів і людей", "анонси\nвід закладів і людей", "анонсів\nвід закладів і людей") }
    static func post_mood_count(_ n: Int) -> String { ukrainianPlural(n, "\(n) анонс", "\(n) анонси", "\(n) анонсів") }
    static func card_sellers(_ n: Int) -> String { ukrainianPlural(n, "\(n) продавець", "\(n) продавці", "\(n) продавців") }
    static func card_others(_ n: Int) -> String { ukrainianPlural(n, "Ще \(n) подія тут", "Ще \(n) події тут", "Ще \(n) подій тут") }
    static func trips_cities(_ n: Int, _ a1: String) -> String { ukrainianPlural(n, "\(n) місто на \(a1)", "\(n) міста на \(a1)", "\(n) міст на \(a1)") }
}

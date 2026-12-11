package com.prism.music.data.prefs

/** Native identity is read from the manifest, never inferred from the file name. */
internal object PrismBackupPolicy {
    const val APP_ID = "com.jared.prismglass"
    const val APPEARANCE_SCHEMA = 1
    fun native(app: String, format: Int, versionCode: Int, appearanceSchema: Int): Boolean =
        app == APP_ID && format == 2 && versionCode >= 1 &&
            (appearanceSchema == APPEARANCE_SCHEMA || (appearanceSchema == 0 && versionCode <= 4))
    private val kinds: Map<String, Char> = buildMap {
        "accent_exact adaptive_compact_navigation album_hero_cover art_shrink_on_pause artist_bio artist_essentials artist_liked artist_you artwork_vivid audio_diagnostics auto_add_sections auto_grid autoplay autoplay_no_repeats backdrop_fade backdrop_motion best_part_button bleed_roomy blend_covers canvas_covers canvas_enabled canvas_fills_background canvas_keep_controls canvas_lighter canvas_lyrics canvas_moves_in_saver canvas_on_cellular canvas_spotify_first canvas_spotify_offered canvas_use_videos canvas_video_first canvas_videos_cellular canvas_with_downloads canvas_with_downloads_cellular car_lyrics car_lyrics_keep_title car_lyrics_on_phone car_lyrics_on_phone_split_184 car_screen_on cast_mark controls_classic cover_flight cover_flight_back crossfade_mark crossfade_shape data_saver desk_mode discord_presence download_likes download_wifi_only downloads_albums embedded_lyrics face_down_pause finish_lyric frosted_glass frosted_pages full_bleed_artwork glass_more greeting_show_name handoff_available haptics hide_status_bar hide_status_bar_player hide_volume_bar home_continue home_customize_button home_customize_top_button home_podcasts_button immersive_controls immersive_player immersive_video keep_shuffle library_playlists_first library_subtitles liquid_glass locate_playing lock_portrait lock_screen_hide_song lock_screen_like lock_screen_output lock_screen_player lock_screen_player_look lock_screen_repeat lock_screen_up_next lock_screen_volume lossless lossless_local lyrics_blur lyrics_bold_lines lyrics_card lyrics_cover_plays lyrics_everywhere lyrics_extra_italic lyrics_file_translation lyrics_file_words lyrics_halo lyrics_on_mobile_data lyrics_on_player lyrics_progress_line lyrics_shadow lyrics_sing_button lyrics_source_button lyrics_steady lyrics_strip_two_lines lyrics_translate lyrics_translate_only lyrics_uppercase lyrics_word_by_word merge_liked_videos milestone_notify mini_cover_color mini_large_cover mini_play_button mini_player_joined mini_prev_button mini_skip_buttons mix mix_auto mix_automix mix_beat_match mix_keep_albums mix_tempo_cellular nav_hide_on_scroll nerd_stats new_install_look new_install_look_repaired_1876 no_video_on_data normalize normalize_albums onboarded own_lossy_files page_picture_accent page_slide panel_swipes pause_fade pause_on_mute performance_mode performance_offered pg2_glass_migration play_count_account play_outlined play_ring player_artist_links player_buttons_pill player_gestures_everywhere player_gestures_under_lyrics player_handle player_nav_band player_remembers_page player_screen_on player_shuffle_repeat player_title_scroll playing_page_color playlist_genres playlist_hero_cover prefer_synced preload_cellular premium_stream pure_black queue_dj_chip queue_headings queue_lengths queue_locked queue_played_moves queue_tidy quick_picks_radio radio_songs_only recap_notify reduce_motion release_notifications replay_hours replay_story_font replay_theme_colors rewind_notification romanize_all row_swipes screen_fades scroll_shows_controls search_keyboard share_youtube_links show_mixing show_output_device show_playing_from show_quality show_track_length show_video_switch sideways_video_full sing_always_ready sing_cellular skip_blend skip_censored skip_silence skip_silence_episodes smart_downloads smart_downloads_cellular smart_downloads_kept_1811 smooth_scrolling soft_spatial songs_everywhere spectrum_bands speed_dial_yours_first speed_dial_youtube_only spotify_mobile_data square_video_covers stop_on_swipe_away supported swipe_tabs tab_line_hidden tv_ambient_black tv_welcomed type_classic video_buttons_hide video_continues video_controls_hide video_full_bleed vinyl_tonearm volume_matches_progress web_remote".split(' ').forEach { put(it, 'b') }
        "accent accent_light auth_user autoplay_max_minutes cache_size_mb double_tap_seek_seconds hold_seek_seconds home_recent_tiles lyrics_bg_color lyrics_bg_color2 lyrics_offset_ms lyrics_other_custom lyrics_sung_custom mix_seconds music_pitch normalize_target play_count_seconds player_art_corners sing_cache_mb sleep_fade surface_color tv_ambient_minutes tv_backdrop_dim video_max_height".split(' ').forEach { put(it, 'i') }
        "account_saved_at font_stamp history_paused_until".split(' ').forEach { put(it, 'l') }
        "app_volume backdrop_dim corner_scale glass_blur glass_frost glass_wash glass_highlights glass_shadow lyrics_backing_size lyrics_blur_amount lyrics_extra_size lyrics_others_alpha lyrics_scale lyrics_spacing menu_blur menu_tint mesh_intensity mesh_speed mini_fill_strength music_speed offline_gb player_backdrop_show player_blur player_gradient_depth radio_tune_depth radio_tune_energy radio_tune_newness scrubber_thickness smart_download_gb soft_spatial_amount surface_tint_strength text_scale tv_lyrics_scale".split(' ').forEach { put(it, 'f') }
        "account_avatar account_email account_name add_to_queue app_font_name artwork_change artwork_swatch audio_quality autoplay_source backdrops bleed_fit button_shape canvas_immersive_source car_device_key car_device_name car_lyrics_lines car_lyrics_style card_size cellular_quality color_source content_country contrast_level cookie corners cover_double_tap cover_long_press cover_shape_albums cover_shape_artists cover_shape_player cover_shape_songs cover_size cover_swipe_left cover_swipe_right cover_swipe_up crossfade_curve data_sync_id dj_flow eq explicit_content font_choice glass_kind greeting_text home_header home_header_height home_header_picture home_hide_kinds home_layout home_playlists home_shortcuts immersive_art immersive_background immersive_lyrics kept_playlists library_columns library_start_tab library_tiles library_view library_views light_style list_rows local_sections local_skip_folders local_sort lock_screen_layout lock_screen_paused lyrics_ahead lyrics_align lyrics_background lyrics_extra_color lyrics_extra_place lyrics_font lyrics_font_name lyrics_gap_mark lyrics_motion lyrics_off lyrics_order lyrics_other_color lyrics_position lyrics_strip_align lyrics_style lyrics_sung_color lyrics_translate_to lyrics_weight mini_player_style mini_progress mini_progress_color mini_swipe_down mini_swipe_left mini_swipe_right mini_swipe_up nav_bar_fill nav_bar_size nav_labels nav_style nav_tabs own_in_mix panel_player performance_keeps pg_library_category_order pg_library_hidden_categories pip_mode played_tap player_background player_buttons player_deck player_hidden_parts player_layout player_menu_hidden player_menu_tiles player_times player_title_align player_title_size player_title_weight preload quick_picks_source recent_shows replay_card replay_card_graph romanize_lyrics scrubber_color scrubber_style scrubber_thumb search_chips search_sections session_buttons shuffle_button spectrum_preset spectrum_stops start_tab surface_tint tab_bar_position tab_icon_tint tab_names tap_song theme_mode title_font title_size transport_style tv_home_layout type_spacing type_weight ui_density vinyl_tonearm_style visitor_data visualizer visualizer_color volume_control".split(' ').forEach { put(it, 's') }
    }
    fun validTagged(name: String, tagged: String): Boolean {
        val kind = kinds[name] ?: return false
        if (tagged.length < 2 || tagged[0] != kind || tagged[1] != ':') return false
        val value = tagged.substring(2)
        return when (kind) {
            'b' -> value == "true" || value == "false"
            'i' -> value.toIntOrNull() != null
            'l' -> value.toLongOrNull() != null
            'f' -> value.toFloatOrNull()?.isFinite() == true
            'd' -> value.toDoubleOrNull()?.isFinite() == true
            'S' -> value.startsWith("[") && value.endsWith("]")
            else -> true
        }
    }
    private val legacyFunctional = setOf(
        "audio_quality",
        "cellular_quality",
        "eq",
        "music_speed",
        "music_pitch",
        "data_saver",
        "download_wifi_only",
        "offline_gb",
        "keep_shuffle",
        "add_to_queue",
        "own_lossy_files",
        "prefer_synced",
        "embedded_lyrics",
        "lyrics_offset_ms",
        "normalize_albums",
        "autoplay",
        "autoplay_max_minutes",
        "autoplay_no_repeats",
        "autoplay_source",
        "cache_size_mb",
        "car_lyrics",
        "car_lyrics_on_phone",
        "crossfade_curve",
        "discord_presence",
        "dj_flow",
        "download_likes",
        "explicit_content",
        "lock_screen_paused",
        "lossless",
        "lossless_local",
        "lyrics_order",
        "lyrics_translate",
        "lyrics_translate_to",
        "mix",
        "mix_auto",
        "mix_automix",
        "mix_beat_match",
        "mix_keep_albums",
        "mix_seconds",
        "mix_tempo_cellular",
        "normalize",
        "normalize_target",
        "own_in_mix",
        "pause_fade",
        "preload",
        "preload_cellular",
        "premium_stream",
        "radio_songs_only",
        "sing_always_ready",
        "sing_cache_mb",
        "sing_cellular",
        "skip_blend",
        "skip_silence",
        "skip_silence_episodes",
        "sleep_fade",
        "smart_download_gb",
        "smart_downloads",
        "smart_downloads_cellular",
        "songs_everywhere",
        "spotify_mobile_data",
        "stop_on_swipe_away",
        "video_continues",
        "volume_control",
        "web_remote",
    )
    private val blocked = setOf("onboarded", "new_install_look", "new_install_look_repaired_1876", "frosted_pages",
        "backdrops", "backgrounds", "font_stamp", "performance_offered", "surface_tint", "surface_color", "surface_tint_strength")
    fun supported(name: String): Boolean = name !in blocked &&
        !name.startsWith("look_") && !name.startsWith("looks_") && !name.startsWith("pg2_") &&
        !name.contains("migration") && !name.endsWith("_offered") && !name.endsWith("_answered")
    fun accepts(name: String, native: Boolean, known: Set<String>, visual: Set<String>): Boolean =
        name in known && supported(name) && (native || (name in legacyFunctional && name !in visual))
    // Legacy data-only restore does not touch unknown shared prefs or files, including old Looks,
    // app icon aliases, photos, downloaded stems and raw preference databases.
    fun settingsFile(name: String, native: Boolean): Boolean =
        name == "shared_prefs/eq_presets.xml" || (native && name == "shared_prefs/icon_style.xml")
}

/*
 * Copyright © 2025 Alain M. (https://github.com/alainm23/planify)
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * General Public License for more details.
 *
 * You should have received a copy of the GNU General Public
 * License along with this program; if not, write to the
 * Free Software Foundation, Inc., 51 Franklin Street, Fifth Floor,
 * Boston, MA 02110-1301 USA
 *
 * Authored by: Alain M. <alainmh23@gmail.com>
 */
 
namespace Chrono {
    /**
     * English date + time combination parser
     * 
     * Supports: tomorrow at 3pm, Monday at 9am, March 15 at 14:30
     */
    public class ENDateTimeComboParser : Object {
        private Regex combo_regex;
        private ENCasualDateParser casual_parser;
        private ENMonthNameParser month_parser;
        private TimeParser time_parser;
        
        public ENDateTimeComboParser () {
            casual_parser = new ENCasualDateParser ();
            month_parser = new ENMonthNameParser ();
            time_parser = new TimeParser ();
            
            try {
                // Match separator " at " between date expression and time expression
                combo_regex = new Regex (
                    "\\s+at\\s+",
                    RegexCompileFlags.CASELESS
                );
            } catch (Error e) {
                warning ("Error creating combo regex: %s", e.message);
            }
        }
        
        public ParseResult? parse (string text) {
            MatchInfo match;
            if (!combo_regex.match (text, 0, out match)) {
                return null;
            }

            while (match.matches ()) {
                int sep_start, sep_end;
                if (match.fetch_pos (0, out sep_start, out sep_end)) {
                    string before = text.substring (0, sep_start);
                    string after = text.substring (sep_end);

                    ParseResult? date_result = casual_parser.parse (before);
                    if (date_result == null) {
                        date_result = month_parser.parse (before);
                    }

                    if (date_result != null && date_result.date != null &&
                        before.substring (date_result.end_index).strip () == "") {
                        ParseResult? time_result = time_parser.parse (after);
                        if (time_result != null && time_result.date != null &&
                            after.substring (0, time_result.start_index).strip () == "") {
                            var combined_date = new DateTime.local (
                                date_result.date.get_year (),
                                date_result.date.get_month (),
                                date_result.date.get_day_of_month (),
                                time_result.date.get_hour (),
                                time_result.date.get_minute (),
                                time_result.date.get_second ()
                            );
                            if (combined_date != null) {
                                int start_pos = date_result.start_index;
                                int end_pos = sep_end + time_result.end_index;
                                var result = new ParseResult ();
                                result.date = combined_date;
                                result.has_explicit_time = true;
                                result.start_index = start_pos;
                                result.end_index = end_pos;
                                result.matched_text = text.substring (start_pos, end_pos - start_pos);
                                return result;
                            }
                        }
                    }
                }

                try {
                    if (!match.next ()) {
                        break;
                    }
                } catch (Error e) {
                    break;
                }
            }

            return null;
        }
    }
}

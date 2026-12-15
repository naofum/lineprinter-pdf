/*
 * Copyright 2026 Naofumi Fukue
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.github.naofum.lineprinter;

/**
 * How the first character of each input line controls the paper.
 */
public enum CarriageControl {

    /**
     * No control characters. Every line is printed on the next line; a form feed ({@code \f})
     * starts a new page, and a page that is full continues on the next one.
     */
    NONE,

    /**
     * ASA (ANSI) control characters in the first column, as in MVS {@code RECFM=FBA} and
     * {@code VBA} datasets: blank prints on the next line, {@code 0} skips one line, {@code -}
     * skips two lines, {@code +} prints over the previous line, and {@code 1} starts a new page.
     * Channel skips {@code 2}-{@code 9} and {@code A}-{@code C} go to the line of that channel in
     * the format, or to the next line when the channel is not defined.
     */
    ASA
}

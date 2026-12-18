// SPDX-License-Identifier: Apache-2.0
// Copyright 2023 André Laugks <alaugks@gmail.com>

package io.github.alaugks.spring.messagesource.xliff;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import javax.xml.XMLConstants;
import org.jspecify.annotations.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Abstract base for reading translation units from a parsed XLIFF document.
 *
 * <p>Subclasses implement version-specific extraction; this class provides the
 * shared utilities (key derivation helpers, text extraction, node traversal)
 * and the {@link #readVersion(Element)} factory helper used before the correct
 * subclass can be chosen.
 */
abstract class XliffDocument {

	/**
	 * Local name of the {@code <source>} element.
	 */
	protected static final String SOURCE = "source";

	/**
	 * Local name of the {@code <target>} element.
	 */
	protected static final String TARGET = "target";

	/**
	 * Inline renderer for extracting text from inline elements.
	 */
	private static final InlineElementRenderer INLINE_RENDERER = new InlineElementRenderer();

	/**
	 * Root element of the parsed XLIFF document.
	 */
	protected final Element root;

	/**
	 * Creates a document reader for the given root element.
	 *
	 * @param root the root element of the parsed XLIFF document.
	 */
	protected XliffDocument(Element root) {
		this.root = root;
	}

	/**
	 * Creates a document reader for the given parsed document.
	 *
	 * @param document the parsed XLIFF document.
	 */
	protected XliffDocument(Document document) {
		this.root = document.getDocumentElement();
	}

	/**
	 * Reads the XLIFF version from the root element without requiring a
	 * concrete subclass instance. Returns {@code null} when the element is not
	 * an XLIFF document or declares no {@code version} attribute.
	 *
	 * @param root the root element of a parsed XML document.
	 * @return the declared XLIFF version string, or {@code null}.
	 */
	public static @Nullable String readVersion(Element root) {
		String localName = root.getLocalName();
		String name = localName != null ? localName : root.getNodeName();
		if (!"xliff".equals(name)) {
			return null;
		}
		String version = root.getAttribute("version");
		return version.isEmpty() ? null : version;
	}

	/**
	 * Returns the XLIFF version declared on the root element, or {@code null}
	 * when absent or when this is not an XLIFF document.
	 *
	 * @return the declared XLIFF version string, or {@code null}.
	 */
	public @Nullable String getXliffVersion() {
		return readVersion(this.root);
	}

	/**
	 * Returns whether the root element is an {@code <xliff>} element.
	 *
	 * @return {@code true} if the root is an XLIFF document element.
	 */
	protected boolean isXliffDocument() {
		return "xliff".equals(elementName(this.root));
	}

	/**
	 * Collects the translation units: every element with the given local name
	 * is handed to the consumer, which puts its key and value into the map.
	 *
	 * @param unitElementName the unit element name ({@code trans-unit} or {@code unit}).
	 * @param consumer       adds one unit element to the map, or skips it.
	 * @return map of key to translated text; empty if the document is
	 *         not an XLIFF document.
	 */
	protected Map<String, String> collectUnits(String unitElementName, BiConsumer<Element, Map<String, String>> consumer) {
		if (!this.isXliffDocument()) {
			return Collections.emptyMap();
		}
		NodeList nodeList = this.root.getElementsByTagName(unitElementName);
		Map<String, String> units = new HashMap<>((int) Math.ceil(nodeList.getLength() / 0.75));
		for (int i = 0; i < nodeList.getLength(); i++) {
			consumer.accept((Element) nodeList.item(i), units);
		}
		return units;
	}

	/**
	 * Returns the first non-null, non-empty value.
	 *
	 * @param values the candidate values, in priority order.
	 * @return the first non-empty value, or {@code ""} if none qualifies.
	 */
	protected String firstNonEmpty(@Nullable String... values) {
		for (String value : values) {
			if (value != null && !value.isEmpty()) {
				return value;
			}
		}
		return "";
	}

	/**
	 * Parses an attribute value as a BCP 47 language tag, as declared by
	 * {@code source-language}/{@code target-language} (XLIFF 1.2) and
	 * {@code srcLang}/{@code trgLang} (XLIFF 2.x).
	 *
	 * @param value the attribute value, as returned by
	 *              {@link Element#getAttribute(String)}.
	 * @return the parsed locale, or {@code null} when the value is empty.
	 */
	protected static @Nullable Locale toLocale(String value) {
		return value.isEmpty() ? null : Locale.forLanguageTag(value);
	}

	/**
	 * Returns the first direct child element with the given local name.
	 *
	 * @param parent    the element whose children are searched.
	 * @param localName the local name to match.
	 * @return the first matching child element, or {@code null} if none.
	 */
	protected static @Nullable Element firstChildElement(Element parent, String localName) {
		return XliffElementSupport.firstChildElement(parent, localName);
	}

	/**
	 * Returns the node's local name, falling back to its node name when no
	 * namespace-aware local name is available.
	 *
	 * @param node the node to name.
	 * @return the local name, or the node name as fallback.
	 */
	protected static String elementName(Node node) {
		return XliffElementSupport.elementName(node);
	}

	/**
	 * Returns the element's text content as the displayable value: trimmed
	 * unless the element's effective {@code xml:space} is {@code "preserve"}.
	 *
	 * @param element the source/target element; may be {@code null}.
	 * @return the (conditionally trimmed) text content; {@code ""} when
	 *         {@code element} is {@code null}.
	 */
	protected String value(@Nullable Element element) {
		String raw = this.rawValue(element);
		return element != null && this.isPreserveSpace(element) ? raw : raw.trim();
	}

	/**
	 * Returns the element's raw text content without trimming.
	 *
	 * @param element the element to read; may be {@code null}.
	 * @return the text content, or {@code ""} when {@code element} is
	 *         {@code null}.
	 */
	protected String rawValue(@Nullable Element element) {
		if (element == null) {
			return "";
		}
		return INLINE_RENDERER.render(element);
	}

	/**
	 * Returns whether whitespace in the element's content is significant, i.e.
	 * the nearest {@code xml:space} declaration on the element or one of its
	 * ancestors is {@code "preserve"}. When no ancestor declares
	 * {@code xml:space}, whitespace is not preserved (the XML default).
	 *
	 * @param element the element whose effective {@code xml:space} is resolved;
	 *                may be {@code null}.
	 * @return {@code true} if the effective {@code xml:space} is
	 *         {@code "preserve"}.
	 */
	protected boolean isPreserveSpace(@Nullable Element element) {
		Node node = element;
		while (node instanceof Element current) {
			String space = this.xmlSpace(current);
			if (!space.isEmpty()) {
				return "preserve".equals(space);
			}
			node = current.getParentNode();
		}
		return false;
	}

	/**
	 * Reads the element's xml:space attribute (XML-namespaced, with
	 * prefixed-name fallback).
	 */
	private String xmlSpace(Element element) {
		String space = element.getAttributeNS(XMLConstants.XML_NS_URI, "space");
		return space.isEmpty() ? element.getAttribute("xml:space") : space;
	}
}

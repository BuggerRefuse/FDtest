"""电子发票 XML 解析。

注意：本模块中的解析器配置是 CNS-A 教学靶场的**故意漏洞**。解析用户提交的
XML 时显式开启外部实体与 DTD 解析，使 `<!ENTITY xxe SYSTEM "file:///app/flag">`
这类声明被 libxml2 解析，并将文件内容带入发票字段。生产代码应禁用实体解析、
DTD 加载与 XInclude，并使用安全的 XML 模式/白名单校验输入。
"""

from __future__ import annotations

from dataclasses import dataclass
from decimal import Decimal, InvalidOperation
from pathlib import Path

from lxml import etree

SAMPLE_XML_PATH = Path(__file__).resolve().parent / "samples" / "invoice.xml"
MAX_XML_BYTES = 256 * 1024
MAX_ITEMS = 50
MISSING = "未提供"


class InvoiceImportError(ValueError):
    """可直接展示给用户的导入错误；不携带解析器内部细节。"""


class InvoiceXMLTooLargeError(InvoiceImportError):
    """XML 报文超过大小上限。"""


def load_sample_xml() -> str:
    return SAMPLE_XML_PATH.read_text(encoding="utf-8")


SAMPLE_XML = load_sample_xml()


@dataclass(frozen=True)
class LineItem:
    name: str
    specification: str
    quantity: str
    unit_price: str
    amount: str


@dataclass(frozen=True)
class InvoicePreview:
    title: str
    number: str
    issue_date: str
    seller_name: str
    seller_tax_id: str
    buyer_name: str
    buyer_tax_id: str
    buyer_address: str
    items: tuple[LineItem, ...]
    item_count: int
    items_truncated: bool
    amount_excluding_tax: str
    tax_amount: str
    total_amount: str
    currency: str


def _string(root: etree._Element, expression: str) -> str:
    value = root.xpath(expression)
    return value.strip() if isinstance(value, str) else ""


def _fallback(value: str, default: str) -> str:
    return value if value else default


def _money(raw: str, currency: str) -> str:
    """格式化金额；异常或过大的数值保持原文（由模板自动转义）。"""

    if not raw:
        return "—"
    try:
        amount = Decimal(raw)
    except (InvalidOperation, ValueError):
        return raw
    # 避免超长数字或极端指数在格式化时分配大量内存。
    if len(raw) > 40 or not amount.is_finite() or abs(amount) >= Decimal("1e15"):
        return raw
    formatted = f"{amount:,.2f}"
    symbols = {"CNY": "¥", "USD": "$", "EUR": "€", "HKD": "HK$", "JPY": "¥"}
    symbol = symbols.get(currency)
    return f"{symbol}{formatted}" if symbol else f"{currency} {formatted}".strip()


def _quantity(quantity: str, unit: str) -> str:
    quantity = quantity or "—"
    return f"{quantity} {unit}".strip() if unit else quantity


def _parse_document(raw: bytes) -> etree._Element:
    """故意不安全的解析器配置（见模块说明）。"""

    parser = etree.XMLParser(
        resolve_entities=True,   # 解析并展开实体（包含外部实体）
        load_dtd=True,           # 加载 DTD，使内部/外部 DTD 声明生效
        dtd_validation=False,    # 不要求文档提供 DTD 校验
        no_network=True,         # 禁止网络加载，保留 file:// 本地实体；避免 SSRF 与联网依赖
        huge_tree=False,         # 关闭超大文档模式，降低资源消耗
    )
    return etree.fromstring(raw, parser=parser)


def parse_invoice(raw: bytes) -> InvoicePreview:
    """解析发票 XML 并返回模板展示模型。

    - 所有解析器异常都转换为不含内部细节的中文业务错误；
    - 本函数不记录原始报文，也不执行任何指令；
    - 其外部实体读取能力是教学靶场的预期漏洞。
    """

    if not raw or not raw.strip():
        raise InvoiceImportError("请粘贴发票 XML 内容或选择一个 XML 文件。")
    if len(raw) > MAX_XML_BYTES:
        raise InvoiceXMLTooLargeError("XML 报文超过 256 KB 限制，请精简后重试。")

    try:
        root = _parse_document(raw)
    except (
        etree.XMLSyntaxError,
        etree.ParserError,
        ValueError,
        UnicodeError,
        LookupError,
        OSError,
    ) as exc:
        raise InvoiceImportError(
            "发票 XML 无法解析，请检查标签是否闭合、字符是否已正确转义后重试。"
        ) from exc

    if root.tag != "invoice":
        raise InvoiceImportError(
            "未识别到有效的发票报文：根节点应为 <invoice>。"
        )

    currency = _string(root, "string(./summary/currency)").upper() or "CNY"
    item_nodes = root.xpath("./lineItems/item")
    item_count = len(item_nodes)
    items: list[LineItem] = []
    for node in item_nodes[:MAX_ITEMS]:
        items.append(
            LineItem(
                name=_fallback(_string(node, "string(./name)"), "未命名项目"),
                specification=_fallback(_string(node, "string(./specification)"), "—"),
                quantity=_quantity(
                    _string(node, "string(./quantity)"),
                    _string(node, "string(./unit)"),
                ),
                unit_price=_money(_string(node, "string(./unitPrice)"), currency),
                amount=_money(_string(node, "string(./amount)"), currency),
            )
        )

    return InvoicePreview(
        title=_fallback(_string(root, "string(./header/title)"), "未命名发票"),
        number=_fallback(_string(root, "string(./header/invoiceNumber)"), MISSING),
        issue_date=_fallback(_string(root, "string(./header/issueDate)"), MISSING),
        seller_name=_fallback(_string(root, "string(./header/seller)"), MISSING),
        seller_tax_id=_fallback(
            _string(root, "string(./header/sellerTaxId)"), MISSING
        ),
        buyer_name=_fallback(_string(root, "string(./buyer/name)"), "未填写"),
        buyer_tax_id=_fallback(_string(root, "string(./buyer/taxId)"), MISSING),
        buyer_address=_fallback(_string(root, "string(./buyer/address)"), MISSING),
        items=tuple(items),
        item_count=item_count,
        items_truncated=item_count > MAX_ITEMS,
        amount_excluding_tax=_money(
            _string(root, "string(./summary/amountExcludingTax)"), currency
        ),
        tax_amount=_money(_string(root, "string(./summary/taxAmount)"), currency),
        total_amount=_money(_string(root, "string(./summary/totalAmount)"), currency),
        currency=currency,
    )

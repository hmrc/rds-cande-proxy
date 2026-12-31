/*
 * Copyright 2025 HM Revenue & Customs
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

package uk.gov.hmrc.rdscandeproxy.euvat.repositories

import oracle.jdbc.OracleTypes
import org.mockito.ArgumentMatchers.*
import org.mockito.Mockito.{inOrder as mockInOrder, mock, never, times, verify, when}
import org.scalatest.BeforeAndAfter
import org.scalatest.concurrent.ScalaFutures.convertScalaFuture
import org.scalatest.matchers.should.Matchers
import org.scalatest.wordspec.AnyWordSpec
import play.api.db.Database
import play.api.test.Helpers.{await, defaultAwaitTimeout}
import uk.gov.hmrc.rdscandeproxy.euvat.models.Attachment
import uk.gov.hmrc.rdscandeproxy.euvat.models.requests.*
import uk.gov.hmrc.rdscandeproxy.euvat.models.responses.*

import java.sql.{Blob, CallableStatement, Connection, ResultSet, SQLException}
import java.time.LocalDateTime
import java.util.Base64
import scala.concurrent.ExecutionContext.Implicits.global

class EuVatCandeRepositorySpec extends AnyWordSpec with Matchers with BeforeAndAfter {

  var db: Database = _
  var repository: EuVatCandeRepository = _
  var mockConnection: Connection = _
  var mockCallableStatement: CallableStatement = _
  var mockResultSet: ResultSet = _
  var mockBlob: Blob = _

  before {
    db                    = mock(classOf[Database])
    mockConnection        = mock(classOf[Connection])
    mockCallableStatement = mock(classOf[CallableStatement])
    mockResultSet         = mock(classOf[ResultSet])
    mockBlob              = mock(classOf[Blob])

    when(db.withConnection(any())).thenAnswer { invocation =>
      val func =
        invocation.getArgument(
          0,
          classOf[Connection => Any]
        )

      func(mockConnection)
    }

    when(db.withTransaction(any())).thenAnswer { invocation =>
      val func =
        invocation.getArgument(
          0,
          classOf[Connection => Any]
        )

      try {
        val result =
          func(mockConnection)

        mockConnection.commit()
        result
      } catch {
        case exception: Throwable =>
          try {
            mockConnection.rollback()
          } catch {
            case _: Throwable =>
              ()
          }

          throw exception
      }
    }

    when(mockConnection.prepareCall(any()))
      .thenReturn(mockCallableStatement)

    when(mockConnection.createBlob())
      .thenReturn(mockBlob)

    repository = new EuVatCandeRepository(db)
  }

  "getLatestApplications" should {
    "return a LatestApplicationResponse with correct data" in {
      val request = LatestApplicationRequest(
        applicantVatRegNumber = "123456789",
        refundingCountry      = Some("LV"),
        startDate             = Some(LocalDateTime.of(2025, 2, 1, 0, 0)),
        endDate               = Some(LocalDateTime.of(2025, 5, 31, 0, 0)),
        representativeId      = Some("rep123"),
        maxNumber             = 10,
        orderBy               = None,
        sortOrder             = None,
        startAt               = None
      )

      when(mockCallableStatement.getObject("p_applications", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_total_applications")).thenReturn(1)

      when(mockResultSet.next()).thenReturn(true, false)
      when(mockResultSet.getLong("application_id")).thenReturn(133L)
      when(mockResultSet.getString("refunding_country_code")).thenReturn("LV")
      when(mockResultSet.getTimestamp("period_start_date")).thenReturn(java.sql.Timestamp.valueOf(LocalDateTime.of(2025, 2, 1, 0, 0)))
      when(mockResultSet.getTimestamp("period_end_date")).thenReturn(java.sql.Timestamp.valueOf(LocalDateTime.of(2025, 5, 31, 23, 59)))
      when(mockResultSet.getString("application_number")).thenReturn("GB0000000000000133")
      when(mockResultSet.getString("application_status")).thenReturn("D")
      when(mockResultSet.getString("submission_status")).thenReturn("S")
      when(mockResultSet.getTimestamp("application_version")).thenReturn(java.sql.Timestamp.valueOf(LocalDateTime.of(2025, 2, 11, 10, 38)))

      val result = repository.getLatestApplications(request).futureValue

      result.totalApplication                       shouldBe 1
      result.applications.head.applicationId        shouldBe 133L
      result.applications.head.refundingCountryCode shouldBe "LV"
    }

    "return empty list when no applications found" in {
      val request = LatestApplicationRequest(
        applicantVatRegNumber = "123456789",
        refundingCountry      = Some("LV"),
        startDate             = Some(LocalDateTime.of(2025, 2, 1, 0, 0)),
        endDate               = Some(LocalDateTime.of(2025, 5, 31, 0, 0)),
        representativeId      = Some("rep123"),
        maxNumber             = 10,
        orderBy               = None,
        sortOrder             = None,
        startAt               = None
      )

      when(mockCallableStatement.getObject("p_applications", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_total_applications")).thenReturn(0)
      when(mockResultSet.next()).thenReturn(false)

      val result = repository.getLatestApplications(request).futureValue

      result.totalApplication shouldBe 0
      result.applications     shouldBe List.empty
    }

    "set null params when optional fields are absent" in {
      val request = LatestApplicationRequest(
        applicantVatRegNumber = "123456789",
        refundingCountry      = None,
        startDate             = None,
        endDate               = None,
        representativeId      = None,
        maxNumber             = 10,
        orderBy               = None,
        sortOrder             = None,
        startAt               = None
      )

      when(mockCallableStatement.getObject("p_applications", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_total_applications")).thenReturn(0)
      when(mockResultSet.next()).thenReturn(false)

      repository.getLatestApplications(request).futureValue

      verify(mockCallableStatement).setNull("p_refunding_country", java.sql.Types.VARCHAR)
      verify(mockCallableStatement).setNull("p_start_date", java.sql.Types.DATE)
      verify(mockCallableStatement).setNull("p_end_date", java.sql.Types.DATE)
      verify(mockCallableStatement).setNull("p_representative_id", java.sql.Types.VARCHAR)
    }
  }

  "addApplication" should {
    "return saved application response" in {
      val appRequest: ApplicationRequest = ApplicationRequest(
        refundingCountryCode          = Some("FR"),
        periodStartDate               = Some(LocalDateTime.of(2025, 1, 1, 0, 0, 0)),
        periodEndDate                 = Some(LocalDateTime.of(2025, 3, 31, 23, 59, 59)),
        applicantEmailAddress         = Some("test@email.com"),
        applicantTelephoneNumber      = Some("0123456789"),
        applicationLanguage           = Some("EN"),
        businessActivityCode1         = Some("7090"),
        businessActivityCode2         = Some("8903"),
        businessActivityCode3         = None,
        representativeId              = None,
        representativeCountryCode     = None,
        representativeEmailAddress    = None,
        representativeIdType          = None,
        representativeTelephoneNumber = None,
        bankAccountOwnerName          = None,
        bankAccountOwnerType          = None,
        iBanCode                      = None,
        bicCode                       = None,
        bankAccountCurrencyCode       = None
      )

      val applicationResponse: ApplicationResponse = ApplicationResponse(1, "GB123456", 1)

      when(mockCallableStatement.getInt("p_application_id")).thenReturn(1)
      when(mockCallableStatement.getString("p_application_number")).thenReturn("GB123456")
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(1)

      val result = await(repository.addApplication(appRequest, "123456789"))
      result shouldBe applicationResponse
    }
  }

  "addPurchase" should {
    "return purchase response" in {
      val purchaseRequest: AddPurchaseRequest = AddPurchaseRequest(
        applicationId               = 123456,
        goodsDescriptionCategory    = "1",
        goodsDescriptionText        = Some("Fuel"),
        goodsDescriptionSubCategory = None,
        simplifiedInvoiceIndicator  = None,
        supplierName                = None,
        supplierAddress1            = None,
        supplierAddress2            = None,
        supplierAddress3            = None,
        supplierVatRegNumber        = None,
        supplierTaxIdentifier       = None,
        invoiceDate                 = None,
        invoiceNumber               = None,
        currencyCode                = None,
        taxableAmount               = None,
        vatAmount                   = None,
        deductibleVatAmount         = None,
        updateSequenceNumber        = 1
      )

      val purchaseResponse: AddPurchaseResponse = AddPurchaseResponse(itemNumber = 4, updateSequenceNumber = 1)

      when(mockCallableStatement.getInt("p_item_number")).thenReturn(4)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(1)

      val result = await(repository.addPurchase(purchaseRequest))
      result shouldBe purchaseResponse
    }
  }

  "addImportation" should {
    "return import response" in {
      val importRequest: AddImportRequest = AddImportRequest(
        applicationId            = 123456,
        goodsDescriptionCategory = "3",
        goodsDescriptionText     = Some("Electronics"),
        updateSequenceNumber     = 1
      )

      val importResponse: AddImportResponse = AddImportResponse(itemNumber = 4, updateSequenceNumber = 1)

      when(mockCallableStatement.getInt("p_item_number")).thenReturn(4)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(1)

      val result = await(repository.addImportation(importRequest))

      result shouldBe importResponse
    }
  }

  "getPurchaseDetails" should {
    "return the purchase record with the update sequence number" in {
      val request = GetPurchaseDetailsRequest(applicationId = 123456, itemNumber = 4)

      when(mockCallableStatement.getObject("p_purchase_details", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(7)

      when(mockResultSet.next()).thenReturn(true, false)
      when(mockResultSet.getString("goods_description_category")).thenReturn("1")
      when(mockResultSet.getString("goods_description_subcategory")).thenReturn("1.1")
      when(mockResultSet.getString("goods_description_text")).thenReturn("Fuel")
      when(mockResultSet.getString("simplified_invoice_indicator")).thenReturn(null)
      when(mockResultSet.getString("supplier_name")).thenReturn("Supplier Ltd")
      when(mockResultSet.getString("supplier_address_1")).thenReturn("1 High Street")
      when(mockResultSet.getString("supplier_address_2")).thenReturn(null)
      when(mockResultSet.getString("supplier_address_3")).thenReturn(null)
      when(mockResultSet.getString("supplier_vat_reg_number")).thenReturn("LV40003567907")
      when(mockResultSet.getString("supplier_tax_identifier")).thenReturn(null)
      when(mockResultSet.getTimestamp("invoice_date")).thenReturn(java.sql.Timestamp.valueOf(LocalDateTime.of(2025, 3, 15, 0, 0)))
      when(mockResultSet.getString("invoice_number")).thenReturn("INV-001")
      when(mockResultSet.getString("currency_code")).thenReturn("EUR")
      when(mockResultSet.getBigDecimal("taxable_amount")).thenReturn(new java.math.BigDecimal("100.50"))
      when(mockResultSet.getBigDecimal("vat_amount")).thenReturn(new java.math.BigDecimal("21.10"))
      when(mockResultSet.getBigDecimal("deductible_vat_amount")).thenReturn(null)

      val result = repository.getPurchaseDetails(request).futureValue

      result shouldBe Some(
        GetPurchaseDetailsResponse(
          goodsDescriptionCategory    = "1",
          goodsDescriptionSubCategory = Some("1.1"),
          goodsDescriptionText        = Some("Fuel"),
          simplifiedInvoiceIndicator  = None,
          supplierName                = Some("Supplier Ltd"),
          supplierAddressLine1        = Some("1 High Street"),
          supplierAddressLine2        = None,
          supplierAddressLine3        = None,
          supplierVatNumber           = Some("LV40003567907"),
          supplierTaxIdentifier       = None,
          invoiceDate                 = Some(LocalDateTime.of(2025, 3, 15, 0, 0)),
          invoiceNumber               = Some("INV-001"),
          currencyCode                = Some("EUR"),
          taxableAmount               = Some(BigDecimal("100.50")),
          vatAmount                   = Some(BigDecimal("21.10")),
          deductibleVatAmount         = None,
          updateSequenceNumber        = 7
        )
      )
    }

    "return None when the cursor holds no purchase record" in {
      val request = GetPurchaseDetailsRequest(applicationId = 123456, itemNumber = 99)

      when(mockCallableStatement.getObject("p_purchase_details", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(7)
      when(mockResultSet.next()).thenReturn(false)

      val result = repository.getPurchaseDetails(request).futureValue
      result shouldBe None
    }
  }

  "getImportationDetails" should {
    "return the importation record with the update sequence number" in {
      val request = GetImportationDetailsRequest(applicationId = 404, itemNumber = 4)

      when(mockCallableStatement.getObject("p_importation_details", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(1)
      when(mockCallableStatement.getDate("p_period_start_date")).thenReturn(java.sql.Date.valueOf(LocalDateTime.of(2026, 1, 1, 0, 0).toLocalDate))

      when(mockResultSet.next()).thenReturn(true, false)
      when(mockResultSet.getLong("application_id")).thenReturn(404L)
      when(mockResultSet.getInt("item_number")).thenReturn(4)
      when(mockResultSet.getTimestamp("issuing_date")).thenReturn(java.sql.Timestamp.valueOf(LocalDateTime.of(2026, 5, 14, 0, 0)))
      when(mockResultSet.getString("supplier_name")).thenReturn("Finnish International")
      when(mockResultSet.getString("supplier_address_1")).thenReturn("356 High Street")
      when(mockResultSet.getString("supplier_address_2")).thenReturn("Rochdale")
      when(mockResultSet.getString("supplier_address_3")).thenReturn("England")
      when(mockResultSet.getString("supplier_country_code")).thenReturn("GB")
      when(mockResultSet.getString("goods_description_category")).thenReturn("10")
      when(mockResultSet.getString("goods_description_subcategory")).thenReturn("10.4.1")
      when(mockResultSet.getString("goods_description_text")).thenReturn("")
      when(mockResultSet.getString("has_sad_reference_number")).thenReturn("true")
      when(mockResultSet.getString("sad_reference_number")).thenReturn("SAD123456789")
      when(mockResultSet.getString("reference_information")).thenReturn("Import declaration reference")
      when(mockResultSet.getString("currency_code")).thenReturn("EUR")
      when(mockResultSet.getBigDecimal("taxable_amount")).thenReturn(new java.math.BigDecimal("1000"))
      when(mockResultSet.getBigDecimal("vat_amount")).thenReturn(new java.math.BigDecimal("99"))
      when(mockResultSet.getBigDecimal("deductible_vat_amount")).thenReturn(new java.math.BigDecimal("40"))

      val result = repository.getImportationDetails(request).futureValue

      result shouldBe Some(
        GetImportationDetailsResponse(
          applicationId               = 404,
          itemNumber                  = 4,
          issuingDate                 = Some(LocalDateTime.of(2026, 5, 14, 0, 0)),
          supplierName                = Some("Finnish International"),
          supplierAddressLine1        = Some("356 High Street"),
          supplierAddressLine2        = Some("Rochdale"),
          supplierAddressLine3        = Some("England"),
          supplierCountryCode         = Some("GB"),
          goodsDescriptionCategory    = "10",
          goodsDescriptionSubCategory = Some("10.4.1"),
          goodsDescriptionText        = Some(""),
          hasSadReferenceNumber       = Some("true"),
          sadReferenceNumber          = Some("SAD123456789"),
          referenceInformation        = Some("Import declaration reference"),
          currencyCode                = Some("EUR"),
          taxableAmount               = Some(BigDecimal("1000")),
          vatAmount                   = Some(BigDecimal("99")),
          deductibleVatAmount         = Some(BigDecimal("40")),
          updateSequenceNumber        = 1,
          periodStartDate             = LocalDateTime.of(2026, 1, 1, 0, 0)
        )
      )
    }

    "return None when the cursor holds no importation record" in {
      val request = GetImportationDetailsRequest(applicationId = 404, itemNumber = 99)

      when(mockCallableStatement.getObject("p_importation_details", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(1)
      when(mockCallableStatement.getDate("p_period_start_date")).thenReturn(java.sql.Date.valueOf(LocalDateTime.of(2026, 1, 1, 0, 0).toLocalDate))
      when(mockResultSet.next()).thenReturn(false)

      val result = repository.getImportationDetails(request).futureValue
      result shouldBe None
    }
  }

  "getSupplierVrnCount" should {
    "return a SupplierVrnCountResponse with the duplicate count" in {
      val request = SupplierVrnCountRequest(
        applicationId = 133,
        itemNumber    = 4,
        vatNumber     = "500000881",
        invoiceNumber = "a444"
      )

      when(mockCallableStatement.getInt("p_count")).thenReturn(3)
      val result = repository.getSupplierVrnCount(request).futureValue
      result.duplicateCount shouldBe 3
    }

    "return zero when no duplicates exist" in {
      val request = SupplierVrnCountRequest(
        applicationId = 133,
        itemNumber    = 4,
        vatNumber     = "500000881",
        invoiceNumber = "a444"
      )

      when(mockCallableStatement.getInt("p_count")).thenReturn(0)
      val result = repository.getSupplierVrnCount(request).futureValue
      result.duplicateCount shouldBe 0
    }
  }

  "getSupplierTaxIdentifierDuplicateCount" should {
    "return the duplicate count from proc" in {
      val req = SupplierTaxIdentifierCountRequest(
        applicationId = 133,
        itemNumber    = 4,
        taxIdentifier = "500000881",
        invoiceNumber = "a444"
      )

      when(mockCallableStatement.getInt("p_count")).thenReturn(4)
      val result = repository.getSupplierTaxIdentifierDuplicateCount(req).futureValue
      result shouldBe 4
    }
  }

  "updatePurchaseDetails" should {
    "return the updated sequence number from proc" in {
      val req = uk.gov.hmrc.rdscandeproxy.euvat.models.requests.UpdatePurchaseDetailsRequest(
        applicationId               = 404,
        itemNumber                  = 4,
        goodsDescriptionCategory    = "10",
        goodsDescriptionSubCategory = Some("10.4.1"),
        goodsDescriptionText        = Some("office stationery and consumables"),
        simplifiedInvoiceIndicator  = Some("false"),
        supplierName                = Some("Finnish International"),
        supplierAddress1            = Some("356 High Street"),
        supplierAddress2            = Some("Rochdale"),
        supplierAddress3            = Some("England"),
        supplierVatRegNumber        = Some("500000881"),
        supplierTaxIdentifier       = Some(""),
        invoiceDate                 = Some(LocalDateTime.of(2026, 5, 14, 0, 0)),
        invoiceNumber               = Some("a444"),
        currencyCode                = Some("EUR"),
        taxableAmount               = Some(BigDecimal(1000)),
        vatAmount                   = Some(BigDecimal(99)),
        deductibleVatAmount         = Some(BigDecimal(40)),
        updateSequenceNumber        = 1
      )

      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2)
      val result = repository.updatePurchaseDetails(req).futureValue
      result shouldBe 2
    }

    "use a single DB connection and call prepareCall for each SP" in {
      val req = uk.gov.hmrc.rdscandeproxy.euvat.models.requests.UpdatePurchaseDetailsRequest(
        applicationId               = 404,
        itemNumber                  = 4,
        goodsDescriptionCategory    = "10",
        goodsDescriptionSubCategory = Some("10.4.1"),
        goodsDescriptionText        = Some("office stationery and consumables"),
        simplifiedInvoiceIndicator  = Some("false"),
        supplierName                = Some("Finnish International"),
        supplierAddress1            = Some("356 High Street"),
        supplierAddress2            = Some("Rochdale"),
        supplierAddress3            = Some("England"),
        supplierVatRegNumber        = Some("500000881"),
        supplierTaxIdentifier       = Some(""),
        invoiceDate                 = Some(LocalDateTime.of(2026, 5, 14, 0, 0)),
        invoiceNumber               = Some("a444"),
        currencyCode                = Some("EUR"),
        taxableAmount               = Some(BigDecimal(1000)),
        vatAmount                   = Some(BigDecimal(99)),
        deductibleVatAmount         = Some(BigDecimal(40)),
        updateSequenceNumber        = 1
      )

      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2)

      val result = repository.updatePurchaseDetails(req).futureValue

      result shouldBe 2
      verify(mockConnection, times(4)).prepareCall(any())
      val inOrderVerifier = mockInOrder(mockConnection)
      inOrderVerifier.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseCategory(?, ?, ?, ?)}")
      inOrderVerifier.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseSubCategory(?, ?, ?, ?)}")
      inOrderVerifier.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseDescription(?, ?, ?, ?)}")
      inOrderVerifier
        .verify(mockConnection)
        .prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseDetails(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}")
    }

    "call prepareCall twice when optional description/subcategory absent" in {
      val req = uk.gov.hmrc.rdscandeproxy.euvat.models.requests.UpdatePurchaseDetailsRequest(
        applicationId               = 404,
        itemNumber                  = 4,
        goodsDescriptionCategory    = "10",
        goodsDescriptionSubCategory = None,
        goodsDescriptionText        = None,
        simplifiedInvoiceIndicator  = Some("false"),
        supplierName                = Some("Finnish International"),
        supplierAddress1            = Some("356 High Street"),
        supplierAddress2            = Some("Rochdale"),
        supplierAddress3            = Some("England"),
        supplierVatRegNumber        = Some("500000881"),
        supplierTaxIdentifier       = Some(""),
        invoiceDate                 = Some(LocalDateTime.of(2026, 5, 14, 0, 0)),
        invoiceNumber               = Some("a444"),
        currencyCode                = Some("EUR"),
        taxableAmount               = Some(BigDecimal(1000)),
        vatAmount                   = Some(BigDecimal(99)),
        deductibleVatAmount         = Some(BigDecimal(40)),
        updateSequenceNumber        = 1
      )

      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(5)

      val result = repository.updatePurchaseDetails(req).futureValue

      result shouldBe 5
      verify(mockConnection, times(4)).prepareCall(any())
    }

    "call prepareCall three times when only description present" in {
      val req = uk.gov.hmrc.rdscandeproxy.euvat.models.requests.UpdatePurchaseDetailsRequest(
        applicationId               = 404,
        itemNumber                  = 4,
        goodsDescriptionCategory    = "10",
        goodsDescriptionSubCategory = None,
        goodsDescriptionText        = Some("office stationery and consumables"),
        simplifiedInvoiceIndicator  = Some("false"),
        supplierName                = Some("Finnish International"),
        supplierAddress1            = Some("356 High Street"),
        supplierAddress2            = Some("Rochdale"),
        supplierAddress3            = Some("England"),
        supplierVatRegNumber        = Some("500000881"),
        supplierTaxIdentifier       = Some(""),
        invoiceDate                 = Some(LocalDateTime.of(2026, 5, 14, 0, 0)),
        invoiceNumber               = Some("a444"),
        currencyCode                = Some("EUR"),
        taxableAmount               = Some(BigDecimal(1000)),
        vatAmount                   = Some(BigDecimal(99)),
        deductibleVatAmount         = Some(BigDecimal(40)),
        updateSequenceNumber        = 1
      )

      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(7)

      val result = repository.updatePurchaseDetails(req).futureValue
      result shouldBe 7

      verify(mockConnection, times(4)).prepareCall(any())
      val inOrderVerifierDesc = mockInOrder(mockConnection)
      inOrderVerifierDesc.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseCategory(?, ?, ?, ?)}")
      inOrderVerifierDesc.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseSubCategory(?, ?, ?, ?)}")
      inOrderVerifierDesc.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseDescription(?, ?, ?, ?)}")
      inOrderVerifierDesc
        .verify(mockConnection)
        .prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseDetails(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}")
    }

    "call prepareCall three times when only subcategory present" in {
      val req = uk.gov.hmrc.rdscandeproxy.euvat.models.requests.UpdatePurchaseDetailsRequest(
        applicationId               = 404,
        itemNumber                  = 4,
        goodsDescriptionCategory    = "10",
        goodsDescriptionSubCategory = Some("10.4.1"),
        goodsDescriptionText        = None,
        simplifiedInvoiceIndicator  = Some("false"),
        supplierName                = Some("Finnish International"),
        supplierAddress1            = Some("356 High Street"),
        supplierAddress2            = Some("Rochdale"),
        supplierAddress3            = Some("England"),
        supplierVatRegNumber        = Some("500000881"),
        supplierTaxIdentifier       = Some(""),
        invoiceDate                 = Some(LocalDateTime.of(2026, 5, 14, 0, 0)),
        invoiceNumber               = Some("a444"),
        currencyCode                = Some("EUR"),
        taxableAmount               = Some(BigDecimal(1000)),
        vatAmount                   = Some(BigDecimal(99)),
        deductibleVatAmount         = Some(BigDecimal(40)),
        updateSequenceNumber        = 1
      )

      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(9)

      val result = repository.updatePurchaseDetails(req).futureValue
      result shouldBe 9

      verify(mockConnection, times(4)).prepareCall(any())
      val inOrderVerifierSub = mockInOrder(mockConnection)
      inOrderVerifierSub.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseCategory(?, ?, ?, ?)}")
      inOrderVerifierSub.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseSubCategory(?, ?, ?, ?)}")
      inOrderVerifierSub.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseDescription(?, ?, ?, ?)}")
      inOrderVerifierSub
        .verify(mockConnection)
        .prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updatePurchaseDetails(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}")
    }

    "rollback the transaction and propagate exception when an intermediate SP fails" in {
      val req = UpdatePurchaseDetailsRequest(
        applicationId               = 404,
        itemNumber                  = 4,
        goodsDescriptionCategory    = "10",
        goodsDescriptionSubCategory = Some("10.4.1"),
        goodsDescriptionText        = Some("office stationery and consumables"),
        simplifiedInvoiceIndicator  = Some("false"),
        supplierName                = Some("Finnish International"),
        supplierAddress1            = Some("356 High Street"),
        supplierAddress2            = Some("Rochdale"),
        supplierAddress3            = Some("England"),
        supplierVatRegNumber        = Some("500000881"),
        supplierTaxIdentifier       = Some(""),
        invoiceDate                 = Some(LocalDateTime.of(2026, 5, 14, 0, 0)),
        invoiceNumber               = Some("a444"),
        currencyCode                = Some("EUR"),
        taxableAmount               = Some(BigDecimal(1000)),
        vatAmount                   = Some(BigDecimal(99)),
        deductibleVatAmount         = Some(BigDecimal(40)),
        updateSequenceNumber        = 1
      )

      val cs1 = mock(classOf[CallableStatement])
      val cs2 = mock(classOf[CallableStatement])
      val cs3 = mock(classOf[CallableStatement])
      val cs4 = mock(classOf[CallableStatement])

      when(mockConnection.prepareCall(any())).thenReturn(cs1, cs2, cs3, cs4)

      when(cs1.getInt("p_update_seq_number")).thenReturn(2)
      when(cs2.execute()).thenThrow(new java.sql.SQLException("SP failure"))

      val thrown = intercept[Exception] {
        repository.updatePurchaseDetails(req).futureValue
      }

      thrown.getMessage should include("SP failure")

      verify(mockConnection).rollback()
      verify(mockConnection, never()).commit()
    }
  }

  "getPurchaseImportList" should {
    "return a PurchaseImportListResponse with correct data" in {
      val request = PurchaseImportListRequest(
        applicationId = 3456789,
        maxNumber     = Some(10),
        orderBy       = 2,
        sortOrder     = "DESC",
        startAt       = 1
      )

      when(mockCallableStatement.getObject("p_purch_and_imp_list")).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_total_items")).thenReturn(1)
      when(mockCallableStatement.getBigDecimal("p_total_deductible_vat")).thenReturn(new java.math.BigDecimal("220"))
      when(mockCallableStatement.execute()).thenReturn(true)

      when(mockResultSet.next()).thenReturn(true, false)
      when(mockResultSet.getInt("item_number")).thenReturn(123)
      when(mockResultSet.getString("item_type")).thenReturn("P")
      when(mockResultSet.getString("goods_description_category")).thenReturn("9")
      when(mockResultSet.getString("goods_description_subcategory")).thenReturn("9.18")
      when(mockResultSet.getString("currency_code")).thenReturn("EU")
      when(mockResultSet.getBigDecimal("deductible_vat_amount")).thenReturn(new java.math.BigDecimal("220"))

      val result = repository.getPurchaseImportList(request).futureValue
      val purchaseImport = result.purchaseImportList.head
      purchaseImport.itemNumber shouldBe 123
      purchaseImport.itemType   shouldBe "P"
      result.totalVatClaims     shouldBe 220
      result.totalItems         shouldBe 1
    }

    "return empty list when no purchase or imports found" in {
      val request = PurchaseImportListRequest(
        applicationId = 805,
        maxNumber     = Some(10),
        orderBy       = 3,
        sortOrder     = "DESC",
        startAt       = 2
      )

      when(mockCallableStatement.getObject("p_purch_and_imp_list")).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_total_items")).thenReturn(0)
      when(mockResultSet.next()).thenReturn(false)

      val result = repository.getPurchaseImportList(request).futureValue

      result.totalItems         shouldBe 0
      result.purchaseImportList shouldBe List.empty
    }
  }

  "deleteApplication" should {
    "call the deleteApplication stored procedure with correct params" in {
      val req = DeleteApplicationRequest(applicationId = 555, updateSequenceNumber = 2)

      await(repository.deleteApplication(req))

      verify(mockConnection).prepareCall(any())
      verify(mockCallableStatement).setInt("p_application_id", 555)
      verify(mockCallableStatement).setInt("p_update_seq_number", 2)
      verify(mockCallableStatement).execute()
    }

    "propagate exception when stored procedure fails" in {
      val req = DeleteApplicationRequest(applicationId = 777, updateSequenceNumber = 3)

      when(mockCallableStatement.execute()).thenThrow(new RuntimeException("SP failure"))

      intercept[RuntimeException] {
        await(repository.deleteApplication(req))
      }
    }
  }

  "deleteImport" should {
    "call the deleteImportationDetails stored procedure with correct params" in {
      val req = DeleteImportRequest(applicationId = 404L, itemNumber = 4, updateSequenceNumber = 1)

      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2)

      val result = repository.deleteImport(req).futureValue
      result shouldBe 2

      verify(mockConnection).prepareCall(any())
      verify(mockCallableStatement).setLong("p_application_id", 404L)
      verify(mockCallableStatement).setInt("p_item_number", 4)
      verify(mockCallableStatement).setInt("p_update_seq_number", 1)
      verify(mockCallableStatement).execute()
    }

    "propagate exception when stored procedure fails" in {
      val req = DeleteImportRequest(applicationId = 999L, itemNumber = 5, updateSequenceNumber = 3)

      when(mockCallableStatement.execute()).thenThrow(new RuntimeException("SP failure"))

      intercept[RuntimeException] {
        repository.deleteImport(req).futureValue
      }
    }
  }

  "updateApplicationDetails" should {
    "call language then details, chaining the update sequence number" in {
      val req = UpdateApplicationDetailsRequest(
        applicationId              = 133,
        applicationLanguage        = "en",
        refundingCountry           = "LV",
        periodStartDate            = LocalDateTime.of(2011, 6, 1, 0, 0),
        periodEndDate              = LocalDateTime.of(2011, 10, 31, 23, 59, 59),
        applicantEmailAddress      = "test@hotmail.com",
        applicantPhoneNumber       = Some("01952233299"),
        representativeCountry      = None,
        representativeEmailAddress = None,
        representativePhoneNumber  = None,
        bankAccountOwnerName       = None,
        bankAccountOwnerType       = None,
        ibanCode                   = None,
        bicCode                    = None,
        bankAccountCurrencyCode    = None,
        businessActivityCode2      = None,
        businessActivityCode3      = None,
        cipherText                 = None,
        encryptionStatus           = None,
        updateSequenceNumber       = 30
      )

      val cs1 = mock(classOf[CallableStatement])
      val cs2 = mock(classOf[CallableStatement])

      when(mockConnection.prepareCall(any())).thenReturn(cs1, cs2)
      when(cs1.getInt("p_update_seq_number")).thenReturn(31)
      when(cs2.getInt("p_update_seq_number")).thenReturn(32)

      val result = repository.updateApplicationDetails(req).futureValue

      result shouldBe 32
      verify(cs1).setString("p_application_language", "en")
      verify(cs1).setInt("p_update_seq_number", 30)
      verify(cs2).setInt("p_update_seq_number", 31)

      verify(mockConnection, times(2)).prepareCall(any())
      val inOrderVerifier = mockInOrder(mockConnection)
      inOrderVerifier.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updateApplicationLanguage(?, ?, ?)}")
      inOrderVerifier
        .verify(mockConnection)
        .prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updateApplicationDetails(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}")
      verify(mockConnection).commit()
    }

    "set mandatory params and pass null for absent optional fields" in {
      val req = UpdateApplicationDetailsRequest(
        applicationId              = 133,
        applicationLanguage        = "en",
        refundingCountry           = "LV",
        periodStartDate            = LocalDateTime.of(2011, 6, 1, 0, 0),
        periodEndDate              = LocalDateTime.of(2011, 10, 31, 23, 59, 59),
        applicantEmailAddress      = "test@hotmail.com",
        applicantPhoneNumber       = Some("01952233299"),
        representativeCountry      = None,
        representativeEmailAddress = None,
        representativePhoneNumber  = None,
        bankAccountOwnerName       = None,
        bankAccountOwnerType       = None,
        ibanCode                   = None,
        bicCode                    = None,
        bankAccountCurrencyCode    = None,
        businessActivityCode2      = None,
        businessActivityCode3      = None,
        cipherText                 = None,
        encryptionStatus           = None,
        updateSequenceNumber       = 30
      )

      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(31)

      repository.updateApplicationDetails(req).futureValue

      // application id is set by both SPs
      verify(mockCallableStatement, times(2)).setLong("p_application_id", 133L)
      verify(mockCallableStatement).setString("p_application_language", "en")
      verify(mockCallableStatement).setString("p_refunding_country_code", "LV")
      verify(mockCallableStatement).setString("p_applicant_email_address", "test@hotmail.com")
      verify(mockCallableStatement).setString("p_applicant_telephone_num", "01952233299")
      verify(mockCallableStatement).setString("p_iban_code", null)
      verify(mockCallableStatement).setString("p_bic_code", null)
      verify(mockCallableStatement).setString("p_cipher_text", null)
    }

    "rollback and not call details when the language SP fails" in {
      val req = UpdateApplicationDetailsRequest(
        applicationId              = 133,
        applicationLanguage        = "en",
        refundingCountry           = "LV",
        periodStartDate            = LocalDateTime.of(2011, 6, 1, 0, 0),
        periodEndDate              = LocalDateTime.of(2011, 10, 31, 23, 59, 59),
        applicantEmailAddress      = "test@hotmail.com",
        applicantPhoneNumber       = Some("01952233299"),
        representativeCountry      = None,
        representativeEmailAddress = None,
        representativePhoneNumber  = None,
        bankAccountOwnerName       = None,
        bankAccountOwnerType       = None,
        ibanCode                   = None,
        bicCode                    = None,
        bankAccountCurrencyCode    = None,
        businessActivityCode2      = None,
        businessActivityCode3      = None,
        cipherText                 = None,
        encryptionStatus           = None,
        updateSequenceNumber       = 30
      )

      val cs1 = mock(classOf[CallableStatement])

      when(mockConnection.prepareCall(any())).thenReturn(cs1)
      when(cs1.execute()).thenThrow(new java.sql.SQLException("SP failure"))

      val thrown = intercept[Exception] {
        repository.updateApplicationDetails(req).futureValue
      }

      thrown.getMessage should include("SP failure")
      verify(mockConnection, times(1)).prepareCall(any())
      verify(mockConnection).rollback()
      verify(mockConnection, never()).commit()
    }

    "rollback the transaction and propagate exception when the details SP fails" in {
      val req = UpdateApplicationDetailsRequest(
        applicationId              = 133,
        applicationLanguage        = "en",
        refundingCountry           = "LV",
        periodStartDate            = LocalDateTime.of(2011, 6, 1, 0, 0),
        periodEndDate              = LocalDateTime.of(2011, 10, 31, 23, 59, 59),
        applicantEmailAddress      = "test@hotmail.com",
        applicantPhoneNumber       = Some("01952233299"),
        representativeCountry      = None,
        representativeEmailAddress = None,
        representativePhoneNumber  = None,
        bankAccountOwnerName       = None,
        bankAccountOwnerType       = None,
        ibanCode                   = None,
        bicCode                    = None,
        bankAccountCurrencyCode    = None,
        businessActivityCode2      = None,
        businessActivityCode3      = None,
        cipherText                 = None,
        encryptionStatus           = None,
        updateSequenceNumber       = 30
      )

      val cs1 = mock(classOf[CallableStatement])
      val cs2 = mock(classOf[CallableStatement])

      when(mockConnection.prepareCall(any())).thenReturn(cs1, cs2)
      when(cs1.getInt("p_update_seq_number")).thenReturn(31)
      when(cs2.execute()).thenThrow(new java.sql.SQLException("SP failure"))

      val thrown = intercept[Exception] {
        repository.updateApplicationDetails(req).futureValue
      }

      thrown.getMessage should include("SP failure")
      verify(mockConnection).rollback()
      verify(mockConnection, never()).commit()
    }
  }

  "updateImportationDetails" should {
    val fullRequest = UpdateImportDetailsRequest(
      applicationId               = 404,
      itemNumber                  = 4,
      goodsDescriptionCategory    = "10",
      goodsDescriptionSubCategory = Some("10.4.1"),
      goodsDescriptionText        = Some("office stationery and consumables"),
      hasSadReferenceNumber       = Some("true"),
      sadReferenceNumber          = Some("SAD123456789"),
      referenceInformation        = Some("Import declaration reference"),
      supplierName                = Some("Finnish International"),
      supplierAddressLine1        = Some("356 High Street"),
      supplierAddressLine2        = Some("Rochdale"),
      supplierAddressLine3        = Some("England"),
      supplierCountryCode         = Some("GB"),
      issuingDate                 = Some(LocalDateTime.of(2026, 5, 14, 0, 0)),
      currencyCode                = Some("EUR"),
      taxableAmount               = Some(BigDecimal(1000)),
      vatAmount                   = Some(BigDecimal(99)),
      deductibleVatAmount         = Some(BigDecimal(40)),
      updateSequenceNumber        = 1
    )

    val minimalRequest = UpdateImportDetailsRequest(
      applicationId            = 404,
      itemNumber               = 4,
      goodsDescriptionCategory = "10",
      updateSequenceNumber     = 1
    )

    "return the final update sequence number after chaining all stored procedures" in {
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2, 3, 4, 5)

      val result = repository.updateImportationDetails(fullRequest).futureValue

      result shouldBe 5
    }

    "call category, sub category, description then details in order inside one transaction" in {
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2, 3, 4, 5)

      repository.updateImportationDetails(fullRequest).futureValue

      val inOrderVerifier = mockInOrder(mockConnection)
      inOrderVerifier.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updateImportationCategory(?, ?, ?, ?)}")
      inOrderVerifier.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updateImportationSubCategory(?, ?, ?, ?)}")
      inOrderVerifier.verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updateImportationDescription(?, ?, ?, ?)}")
      inOrderVerifier
        .verify(mockConnection)
        .prepareCall(
          "{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updateImportationDetails(?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)}"
        )
      verify(db).withTransaction(any())
    }

    "thread the update sequence number through each stored procedure" in {
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2, 3, 4, 5)

      repository.updateImportationDetails(fullRequest).futureValue

      verify(mockCallableStatement).setInt("p_update_seq_number", 1)
      verify(mockCallableStatement).setInt("p_update_seq_number", 2)
      verify(mockCallableStatement).setInt("p_update_seq_number", 3)
      verify(mockCallableStatement).setInt("p_update_seq_number", 4)
    }

    "still call sub category and description and bind nulls when they are absent" in {
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2, 3, 4, 5)

      val result = repository.updateImportationDetails(minimalRequest).futureValue

      result shouldBe 5
      verify(mockConnection, times(4)).prepareCall(any())
      verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updateImportationSubCategory(?, ?, ?, ?)}")
      verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updateImportationDescription(?, ?, ?, ?)}")
      verify(mockCallableStatement).setString("p_importation_subcategory", null)
      verify(mockCallableStatement).setString("p_goods_description_text", null)
    }

    "set every parameter from the request" in {
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2, 3, 4, 5)

      repository.updateImportationDetails(fullRequest).futureValue

      verify(mockCallableStatement, times(4)).setLong("p_application_id", 404L)
      verify(mockCallableStatement, times(4)).setInt("p_item_number", 4)
      verify(mockCallableStatement).setString("p_goods_description_category", "10")
      verify(mockCallableStatement).setString("p_importation_subcategory", "10.4.1")
      verify(mockCallableStatement).setString("p_goods_description_text", "office stationery and consumables")
      verify(mockCallableStatement).setString("p_has_sad_reference_number", "true")
      verify(mockCallableStatement).setString("p_sad_reference_number", "SAD123456789")
      verify(mockCallableStatement).setString("p_reference_information", "Import declaration reference")
      verify(mockCallableStatement).setString("p_supplier_name", "Finnish International")
      verify(mockCallableStatement).setString("p_supplier_address_1", "356 High Street")
      verify(mockCallableStatement).setString("p_supplier_address_2", "Rochdale")
      verify(mockCallableStatement).setString("p_supplier_address_3", "England")
      verify(mockCallableStatement).setString("p_supplier_country_code", "GB")
      verify(mockCallableStatement).setDate("p_issuing_date", java.sql.Date.valueOf("2026-05-14"))
      verify(mockCallableStatement).setString("p_currency_code", "EUR")
      verify(mockCallableStatement).setBigDecimal("p_taxable_amount", BigDecimal(1000).bigDecimal)
      verify(mockCallableStatement).setBigDecimal("p_vat_amount", BigDecimal(99).bigDecimal)
      verify(mockCallableStatement).setBigDecimal("p_deductible_vat_amount", BigDecimal(40).bigDecimal)
      verify(mockCallableStatement, times(4)).registerOutParameter("p_update_seq_number", java.sql.Types.INTEGER)
    }

    "pass null for every absent optional details field" in {
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2, 3, 4, 5)

      repository.updateImportationDetails(minimalRequest).futureValue

      verify(mockCallableStatement).setString("p_has_sad_reference_number", null)
      verify(mockCallableStatement).setString("p_sad_reference_number", null)
      verify(mockCallableStatement).setString("p_reference_information", null)
      verify(mockCallableStatement).setString("p_supplier_name", null)
      verify(mockCallableStatement).setString("p_supplier_address_1", null)
      verify(mockCallableStatement).setString("p_supplier_address_2", null)
      verify(mockCallableStatement).setString("p_supplier_address_3", null)
      verify(mockCallableStatement).setString("p_supplier_country_code", null)
      verify(mockCallableStatement).setString("p_currency_code", null)
      verify(mockCallableStatement).setNull("p_issuing_date", java.sql.Types.DATE)
      verify(mockCallableStatement).setNull("p_taxable_amount", java.sql.Types.NUMERIC)
      verify(mockCallableStatement).setNull("p_vat_amount", java.sql.Types.NUMERIC)
      verify(mockCallableStatement).setNull("p_deductible_vat_amount", java.sql.Types.NUMERIC)
      verify(mockCallableStatement, never()).setDate(any[String](), any[java.sql.Date]())
      verify(mockCallableStatement, never()).setBigDecimal(any[String](), any[java.math.BigDecimal]())
    }

    "fail and stop the chain when a stored procedure fails" in {
      when(mockCallableStatement.execute()).thenThrow(new java.sql.SQLException("SP failure"))

      val thrown = intercept[Exception] {
        repository.updateImportationDetails(fullRequest).futureValue
      }

      thrown.getMessage should include("SP failure")
      verify(mockConnection, times(1)).prepareCall(any())
      verify(mockCallableStatement, never()).getInt("p_update_seq_number")
    }
  }

  "deletePurchase" should {
    "call the deletePurchaseDetails SP and return the new update sequence number" in {
      val req = DeletePurchaseRequest(applicationId = 404, itemNumber = 4, updateSequenceNumber = 1)

      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2)

      val result = repository.deletePurchase(req).futureValue

      result shouldBe 2
      verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.deletePurchaseDetails(?, ?, ?)}")
      verify(mockCallableStatement).setLong("p_application_id", 404L)
      verify(mockCallableStatement).setInt("p_item_number", 4)
      verify(mockCallableStatement).setInt("p_update_seq_number", 1)
      verify(mockCallableStatement).execute()
    }

    "propagate exception when stored procedure fails" in {
      val req = DeletePurchaseRequest(applicationId = 404, itemNumber = 99, updateSequenceNumber = 1)

      when(mockCallableStatement.execute()).thenThrow(new java.sql.SQLException("SP failure"))

      val thrown = intercept[Exception] {
        repository.deletePurchase(req).futureValue
      }

      thrown.getMessage should include("SP failure")
    }
  }

  "getSadReferenceCount" should {
    "return a SadReferenceCountResponse with the duplicate count" in {
      val request = SadReferenceCountRequest(
        applicationId      = 133,
        itemNumber         = 4,
        sadReferenceNumber = "500000881"
      )

      when(mockCallableStatement.getInt("p_count")).thenReturn(3)
      val result = repository.getSadReferenceCount(request).futureValue
      result.duplicateCount shouldBe 3
    }

    "return zero when no duplicates exist" in {
      val request = SadReferenceCountRequest(
        applicationId      = 133,
        itemNumber         = 4,
        sadReferenceNumber = "500000881"
      )

      when(mockCallableStatement.getInt("p_count")).thenReturn(0)
      val result = repository.getSadReferenceCount(request).futureValue
      result.duplicateCount shouldBe 0
    }
  }

  "getReferenceInformationCount" should {
    val count = 1
    val itemNumber = 3
    val applicationId = 123
    val request = ReferenceInfoCountRequest(applicationId, itemNumber)

    "call the getReferenceInformationCount stored procedure" in {
      when(mockCallableStatement.getInt("p_count")).thenReturn(count)

      val result = repository.getReferenceInformationCount(request).futureValue

      result shouldBe ReferenceInfoCountResponse(count)

      verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_RETRIEVAL.getReferenceInformationCount(?, ?, ?)}")
      verify(mockCallableStatement).setLong("p_application_id", applicationId)
      verify(mockCallableStatement).setInt("p_item_number", itemNumber)
      verify(mockCallableStatement).registerOutParameter("p_count", OracleTypes.NUMBER)
      verify(mockCallableStatement).execute()
    }

    "propagate exception when stored procedure fails" in {
      val errorMessage = "Stored procedure failure"

      when(mockCallableStatement.execute()).thenThrow(new RuntimeException(errorMessage))

      val result = intercept[RuntimeException](repository.getReferenceInformationCount(request).futureValue)

      result.getMessage should include(errorMessage)
    }
  }

  "getApplicationDetails" should {
    "return application details from the stored procedure" in {
      val periodStart = LocalDateTime.of(2011, 6, 1, 0, 0)
      val periodEnd = LocalDateTime.of(2011, 10, 31, 23, 59, 59)
      val version = LocalDateTime.of(2009, 2, 1, 0, 0)

      when(mockCallableStatement.getObject("p_application", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockResultSet.next()).thenReturn(true, false)
      when(mockResultSet.getLong("application_id")).thenReturn(133L)
      when(mockResultSet.getString("application_number")).thenReturn("GB123456789")
      when(mockResultSet.getString("refunding_country_code")).thenReturn("LV")
      when(mockResultSet.getTimestamp("application_version")).thenReturn(java.sql.Timestamp.valueOf(version))
      when(mockResultSet.getTimestamp("period_start_date")).thenReturn(java.sql.Timestamp.valueOf(periodStart))
      when(mockResultSet.getTimestamp("period_end_date")).thenReturn(java.sql.Timestamp.valueOf(periodEnd))
      when(mockResultSet.getString("applicant_vat_reg_number")).thenReturn("123456789")
      when(mockResultSet.getString("applicant_email_address")).thenReturn("applicant@example.com")
      when(mockResultSet.getString("business_activity_code1")).thenReturn("2345")
      when(mockResultSet.getInt("update_seq_number")).thenReturn(2)
      when(mockResultSet.getString("application_status")).thenReturn("D")
      when(mockResultSet.getString("submission_status")).thenReturn("S")

      val response = repository.getApplicationDetails(133L).futureValue

      response.applicationDetails                              should have size 1
      response.applicationDetails.head.applicationId         shouldBe 133L
      response.applicationDetails.head.applicationNumber     shouldBe Some("GB123456789")
      response.applicationDetails.head.refundingCountryCode  shouldBe Some("LV")
      response.applicationDetails.head.periodStartDate       shouldBe Some(periodStart)
      response.applicationDetails.head.periodEndDate         shouldBe Some(periodEnd)
      response.applicationDetails.head.applicantVatRegNumber shouldBe Some("123456789")
      response.applicationDetails.head.applicantEmailAddress shouldBe Some("applicant@example.com")
      response.applicationDetails.head.businessActivityCode1 shouldBe Some("2345")
      response.applicationDetails.head.applicationStatus     shouldBe Some("D")
      response.applicationDetails.head.submissionStatus      shouldBe Some("S")

      verify(mockConnection).prepareCall(
        "{call EUVAT_FILE_DATA.EU_VAT_RETRIEVAL.getApplicationDetails(?, ?)}"
      )
      verify(mockCallableStatement).setLong("p_application_id", 133L)
      verify(mockCallableStatement).registerOutParameter("p_application", OracleTypes.CURSOR)
      verify(mockResultSet).close()
    }

    "return an empty applicationDetails list when the cursor has no rows" in {
      when(mockCallableStatement.getObject("p_application", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockResultSet.next()).thenReturn(false)

      repository.getApplicationDetails(133L).futureValue.applicationDetails shouldBe empty
    }
  }

  "getAttachmentDetails" should {
    "return the attachment record with the update sequence number" in {
      val request = GetAttachmentDetailsRequest(applicationId = 404L, attachmentNumber = 4)

      when(mockCallableStatement.getObject("p_attachment", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(10)

      when(mockResultSet.next()).thenReturn(true, false)
      when(mockResultSet.getInt("attachment_number")).thenReturn(4)
      when(mockResultSet.getString("file_name")).thenReturn("test.pdf")
      when(mockResultSet.getString("file_type")).thenReturn("pdf")
      when(mockResultSet.getString("file_description")).thenReturn("pdf file attached")
      when(mockResultSet.getInt("file_size")).thenReturn(42)

      val result = repository.getAttachmentDetails(request).futureValue

      result shouldBe Some(
        GetAttachmentDetailsResponse(
          attachmentNumber     = 4,
          fileName             = Some("test.pdf"),
          fileType             = Some("pdf"),
          fileDescription      = Some("pdf file attached"),
          fileSize             = Some(42),
          updateSequenceNumber = 10
        )
      )
    }

    "return None when the cursor holds no attachment record" in {
      val request = GetAttachmentDetailsRequest(applicationId = 404L, attachmentNumber = 99)

      when(mockCallableStatement.getObject("p_attachment", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(10)
      when(mockResultSet.next()).thenReturn(false)

      val result = repository.getAttachmentDetails(request).futureValue
      result shouldBe None
    }
  }

  "getFullAttachmentDetails" should {
    "return the full attachment record with Base64 file content and the update sequence number" in {
      val request = GetFullAttachmentDetailsRequest(applicationId = 404L, attachmentNumber = 4)
      val fileBytes = "test file content".getBytes("UTF-8")

      when(mockCallableStatement.getObject("p_attachment", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(10)

      when(mockResultSet.next()).thenReturn(true, false)
      when(mockResultSet.getInt("attachment_number")).thenReturn(4)
      when(mockResultSet.getString("file_name")).thenReturn("test.pdf")
      when(mockResultSet.getString("file_type")).thenReturn("pdf")
      when(mockResultSet.getString("file_description")).thenReturn("pdf file attached")
      when(mockResultSet.getBigDecimal("file_size")).thenReturn(new java.math.BigDecimal(42))
      when(mockResultSet.getBytes("file_content")).thenReturn(fileBytes)

      val result = repository.getFullAttachmentDetails(request).futureValue

      result shouldBe Some(
        GetFullAttachmentDetailsResponse(
          attachmentNumber     = 4,
          fileName             = Some("test.pdf"),
          fileType             = Some("pdf"),
          fileDescription      = Some("pdf file attached"),
          fileSize             = Some(42),
          fileContent          = Some(Base64.getEncoder.encodeToString(fileBytes)),
          updateSequenceNumber = 10
        )
      )

      verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_RETRIEVAL.getFullAttachment(?, ?, ?, ?)}")
      verify(mockCallableStatement).setLong("p_application_id", 404L)
      verify(mockCallableStatement).setInt("p_attachment_number", 4)
      verify(mockCallableStatement).registerOutParameter("p_attachment", OracleTypes.CURSOR)
      verify(mockCallableStatement).registerOutParameter("p_update_seq_number", OracleTypes.NUMBER)
      verify(mockResultSet).close()
    }

    "return None for fileSize and fileContent when the columns are null" in {
      val request = GetFullAttachmentDetailsRequest(applicationId = 404L, attachmentNumber = 4)

      when(mockCallableStatement.getObject("p_attachment", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(10)

      when(mockResultSet.next()).thenReturn(true, false)
      when(mockResultSet.getInt("attachment_number")).thenReturn(4)
      when(mockResultSet.getBigDecimal("file_size")).thenReturn(null)
      when(mockResultSet.getBytes("file_content")).thenReturn(null)

      val result = repository.getFullAttachmentDetails(request).futureValue

      result.flatMap(_.fileSize)    shouldBe None
      result.flatMap(_.fileContent) shouldBe None
    }

    "return None when the cursor holds no attachment record" in {
      val request = GetFullAttachmentDetailsRequest(applicationId = 404L, attachmentNumber = 99)

      when(mockCallableStatement.getObject("p_attachment", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(10)
      when(mockResultSet.next()).thenReturn(false)

      repository.getFullAttachmentDetails(request).futureValue shouldBe None
    }

    "propagate exception when stored procedure fails" in {
      val request = GetFullAttachmentDetailsRequest(applicationId = 404L, attachmentNumber = 4)

      when(mockCallableStatement.execute()).thenThrow(new java.sql.SQLException("SP failure"))

      val thrown = intercept[Exception](repository.getFullAttachmentDetails(request).futureValue)
      thrown.getMessage should include("SP failure")
    }
  }

  "getAllAttachments" should {
    "return the attachment records and the total attachments" in {
      val request = GetAllAttachmentsRequest(applicationId = 104L)

      when(mockCallableStatement.getObject("p_attachments", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_total_attachments")).thenReturn(2)

      when(mockResultSet.next()).thenReturn(true, true, false)
      when(mockResultSet.getInt("attachment_number")).thenReturn(1, 2)
      when(mockResultSet.getString("file_name")).thenReturn("hotel-invoice.pdf", "fuel-receipt.jpg")
      when(mockResultSet.getString("file_type")).thenReturn("pdf", "jpg")
      when(mockResultSet.getString("file_description")).thenReturn("Hotel invoice", null)
      when(mockResultSet.getObject("file_size")).thenReturn(Integer.valueOf(1825), null)
      when(mockResultSet.getInt("file_size")).thenReturn(1825)

      val result = repository.getAllAttachments(request).futureValue

      result shouldBe GetAllAttachmentsResponse(
        attachments = List(
          Attachment(1, Some("hotel-invoice.pdf"), Some("pdf"), Some("Hotel invoice"), Some(1825)),
          Attachment(2, Some("fuel-receipt.jpg"), Some("jpg"), None, None)
        ),
        totalAttachments = 2
      )
    }

    "return an empty list when the cursor holds no attachment records" in {
      val request = GetAllAttachmentsRequest(applicationId = 104L)

      when(mockCallableStatement.getObject("p_attachments", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockCallableStatement.getInt("p_total_attachments")).thenReturn(0)
      when(mockResultSet.next()).thenReturn(false)

      repository.getAllAttachments(request).futureValue shouldBe GetAllAttachmentsResponse(Nil, 0)
    }

    "use the default paging and sorting values when they are not supplied" in {
      val request = GetAllAttachmentsRequest(applicationId = 104L)

      when(mockCallableStatement.getObject("p_attachments", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockResultSet.next()).thenReturn(false)

      repository.getAllAttachments(request).futureValue

      verify(mockCallableStatement).setLong("p_application_id", 104L)
      verify(mockCallableStatement).setInt("p_order_by", 0)
      verify(mockCallableStatement).setString("p_sort_order", "ASC")
      verify(mockCallableStatement).setInt("p_start_at", 0)
      verify(mockCallableStatement).setInt("p_max_number", 10)
      verify(mockCallableStatement).registerOutParameter("p_attachments", OracleTypes.CURSOR)
      verify(mockCallableStatement).registerOutParameter("p_total_attachments", OracleTypes.NUMBER)
    }

    "pass the supplied paging and sorting values to the stored procedure" in {
      val request = GetAllAttachmentsRequest(
        applicationId = 104L,
        orderBy       = Some(1),
        sortOrder     = Some("DESC"),
        startAt       = Some(10),
        maxNumber     = Some(5)
      )

      when(mockCallableStatement.getObject("p_attachments", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockResultSet.next()).thenReturn(false)

      repository.getAllAttachments(request).futureValue

      verify(mockCallableStatement).setInt("p_order_by", 1)
      verify(mockCallableStatement).setString("p_sort_order", "DESC")
      verify(mockCallableStatement).setInt("p_start_at", 10)
      verify(mockCallableStatement).setInt("p_max_number", 5)
    }

    "fail when the stored procedure call throws" in {
      val request = GetAllAttachmentsRequest(applicationId = 104L)

      when(mockCallableStatement.execute()).thenThrow(new SQLException("ORA-06550"))

      repository.getAllAttachments(request).failed.futureValue shouldBe a[SQLException]
    }
  }

  "deleteAttachment" should {
    "call the deleteAttachment stored procedure with correct params" in {
      val req = DeleteAttachmentRequest(applicationId = 404L, attachmentNumber = 4, updateSequenceNumber = 1)

      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(2)

      val result = repository.deleteAttachment(req).futureValue
      result shouldBe DeleteAttachmentResponse(2)

      verify(mockConnection).prepareCall(any())
      verify(mockCallableStatement).setLong("p_application_id", 404L)
      verify(mockCallableStatement).setInt("p_attachment_number", 4)
      verify(mockCallableStatement).setInt("p_update_seq_number", 1)
      verify(mockCallableStatement).execute()
    }

    "propagate exception when stored procedure fails" in {
      val req = DeleteAttachmentRequest(applicationId = 999L, attachmentNumber = 5, updateSequenceNumber = 3)

      when(mockCallableStatement.execute()).thenThrow(new RuntimeException("SP failure"))

      intercept[RuntimeException] {
        repository.deleteAttachment(req).futureValue
      }
    }
  }

  "addAttachment" should {

    val fileContent =
      Array[Byte](1, 2, 3, 4, 5)

    val request =
      AddAttachmentRequest(
        applicationId        = 123456L,
        fileName             = "invoice.pdf",
        fileType             = "pdf",
        fileDescription      = Some("Supporting invoice"),
        fileSize             = 1,
        fileContent          = fileContent,
        updateSequenceNumber = 1
      )

    "call the addAttachment stored procedure and return the attachment number and updated sequence number" in {

      when(mockCallableStatement.getInt("p_attachment_number"))
        .thenReturn(4)

      when(mockCallableStatement.getInt("p_update_seq_number"))
        .thenReturn(2)

      val result =
        repository
          .addAttachment(request)
          .futureValue

      result shouldBe AddAttachmentResponse(
        attachmentNumber     = 4,
        updateSequenceNumber = 2
      )

      verify(mockConnection).prepareCall(
        "{call EUVAT_FILE_DATA.EU_VAT_UPDATE.addAttachment(?, ?, ?, ?, ?, ?, ?, ?)}"
      )

      verify(mockCallableStatement).setLong(
        "p_application_id",
        123456L
      )

      verify(mockCallableStatement).setString(
        "p_file_name",
        "invoice.pdf"
      )

      verify(mockCallableStatement).setString(
        "p_file_type",
        "pdf"
      )

      verify(mockCallableStatement).setString(
        "p_file_description",
        "Supporting invoice"
      )

      verify(mockCallableStatement).setInt(
        "p_file_size",
        1
      )

      verify(mockCallableStatement).setInt(
        "p_update_seq_number",
        1
      )

      verify(mockCallableStatement).registerOutParameter(
        "p_update_seq_number",
        OracleTypes.NUMBER
      )

      verify(mockCallableStatement).registerOutParameter(
        "p_attachment_number",
        OracleTypes.NUMBER
      )

      verify(mockCallableStatement).execute()
    }

    "bind the file content as a BLOB" in {

      when(mockCallableStatement.getInt("p_attachment_number"))
        .thenReturn(4)

      when(mockCallableStatement.getInt("p_update_seq_number"))
        .thenReturn(2)

      repository
        .addAttachment(request)
        .futureValue

      verify(mockConnection).createBlob()

      verify(mockBlob).setBytes(
        org.mockito.ArgumentMatchers.eq(1L),
        org.mockito.ArgumentMatchers.argThat[scala.Array[Byte]](bytes => bytes.toSeq == fileContent.toSeq)
      )

      verify(mockCallableStatement).setBlob(
        "p_file_content",
        mockBlob
      )
    }

    "free the BLOB after the stored procedure completes successfully" in {

      when(mockCallableStatement.getInt("p_attachment_number"))
        .thenReturn(4)

      when(mockCallableStatement.getInt("p_update_seq_number"))
        .thenReturn(2)

      repository
        .addAttachment(request)
        .futureValue

      verify(mockBlob).free()
    }

    "pass null when file description is absent" in {

      val requestWithoutDescription =
        request.copy(
          fileDescription = None
        )

      when(mockCallableStatement.getInt("p_attachment_number"))
        .thenReturn(4)

      when(mockCallableStatement.getInt("p_update_seq_number"))
        .thenReturn(2)

      repository
        .addAttachment(requestWithoutDescription)
        .futureValue

      verify(mockCallableStatement).setString(
        "p_file_description",
        null
      )
    }

    "propagate an exception when the stored procedure fails" in {

      when(mockCallableStatement.execute())
        .thenThrow(
          new java.sql.SQLException("SP failure")
        )

      val thrown =
        repository
          .addAttachment(request)
          .failed
          .futureValue

      thrown          shouldBe a[java.sql.SQLException]
      thrown.getMessage should include("SP failure")
    }

    "free the BLOB when the stored procedure fails" in {

      when(mockCallableStatement.execute())
        .thenThrow(
          new java.sql.SQLException("SP failure")
        )

      repository
        .addAttachment(request)
        .failed
        .futureValue

      verify(mockBlob).free()
    }
  }

  "getApplicationCounts" should {
    "return all three counts from the stored procedure" in {
      when(mockCallableStatement.getInt("p_purchase_count")).thenReturn(2)
      when(mockCallableStatement.getInt("p_importation_count")).thenReturn(3)
      when(mockCallableStatement.getInt("p_attachment_count")).thenReturn(4)

      val result = repository.getApplicationCounts(133L).futureValue

      result shouldBe GetApplicationCountsResponse(purchaseCount = 2, importCount = 3, attachmentCount = 4)
      verify(mockConnection).prepareCall(
        "{call EUVAT_FILE_DATA.EU_VAT_RETRIEVAL.getApplicationCounts(?, ?, ?, ?)}"
      )
      verify(mockCallableStatement).setLong("p_application_id", 133L)
      verify(mockCallableStatement).registerOutParameter("p_purchase_count", OracleTypes.NUMBER)
      verify(mockCallableStatement).registerOutParameter("p_importation_count", OracleTypes.NUMBER)
      verify(mockCallableStatement).registerOutParameter("p_attachment_count", OracleTypes.NUMBER)
      verify(mockCallableStatement).execute()
    }
  }

  "getApplicationForSubmission" should {
    "return application, importations, purchases and attachments from the stored procedure" in {
      val periodStart = LocalDateTime.of(2026, 1, 1, 0, 0)
      val issuingDate = LocalDateTime.of(2026, 2, 10, 0, 0)
      val invoiceDate = LocalDateTime.of(2026, 3, 15, 0, 0)

      val applicationCursor = mock(classOf[ResultSet])
      val importCursor = mock(classOf[ResultSet])
      val purchaseCursor = mock(classOf[ResultSet])
      val attachmentCursor = mock(classOf[ResultSet])

      when(mockCallableStatement.getObject("p_application_details", classOf[ResultSet])).thenReturn(applicationCursor)
      when(mockCallableStatement.getObject("p_importations", classOf[ResultSet])).thenReturn(importCursor)
      when(mockCallableStatement.getObject("p_purchase_details", classOf[ResultSet])).thenReturn(purchaseCursor)
      when(mockCallableStatement.getObject("p_attachments", classOf[ResultSet])).thenReturn(attachmentCursor)

      when(applicationCursor.next()).thenReturn(true, false)
      when(applicationCursor.getLong("application_id")).thenReturn(133L)
      when(applicationCursor.getString("application_number")).thenReturn("GB123456789")
      when(applicationCursor.getString("refunding_country_code")).thenReturn("EE")
      when(applicationCursor.getTimestamp("period_start_date")).thenReturn(java.sql.Timestamp.valueOf(periodStart))
      when(applicationCursor.getString("iban_code")).thenReturn("encrypted-iban")
      when(applicationCursor.getInt("update_seq_number")).thenReturn(3)
      when(applicationCursor.getString("application_status")).thenReturn("D")
      when(applicationCursor.getString("submission_status")).thenReturn("P")

      when(importCursor.next()).thenReturn(true, false)
      when(importCursor.getBigDecimal("item_number")).thenReturn(new java.math.BigDecimal(1))
      when(importCursor.getString("goods_description_category")).thenReturn("1")
      when(importCursor.getString("has_sad_reference_number")).thenReturn("true")
      when(importCursor.getString("sad_reference_number")).thenReturn("SAD123")
      when(importCursor.getTimestamp("issuing_date")).thenReturn(java.sql.Timestamp.valueOf(issuingDate))
      when(importCursor.getString("supplier_address_1")).thenReturn("1 High Street")
      when(importCursor.getBigDecimal("taxable_amount")).thenReturn(new java.math.BigDecimal("100.00"))

      when(purchaseCursor.next()).thenReturn(true, true, false)
      when(purchaseCursor.getBigDecimal("item_number")).thenReturn(new java.math.BigDecimal(2), new java.math.BigDecimal(3))
      when(purchaseCursor.getString("goods_description_category")).thenReturn("2")
      when(purchaseCursor.getString("supplier_vat_reg_number")).thenReturn("EE123456789")
      when(purchaseCursor.getTimestamp("invoice_date")).thenReturn(java.sql.Timestamp.valueOf(invoiceDate))
      when(purchaseCursor.getBigDecimal("vat_amount")).thenReturn(new java.math.BigDecimal("20.00"))

      when(attachmentCursor.next()).thenReturn(true, false)
      when(attachmentCursor.getBigDecimal("attachment_number")).thenReturn(new java.math.BigDecimal(1))
      when(attachmentCursor.getString("file_name")).thenReturn("invoice.pdf")
      when(attachmentCursor.getBigDecimal("file_size")).thenReturn(new java.math.BigDecimal(42))
      when(attachmentCursor.getBytes("file_content")).thenReturn("test file content".getBytes)

      val response = repository.getApplicationForSubmission(133L).futureValue

      response.applicationDetails                          should have size 1
      response.applicationDetails.head.applicationId     shouldBe 133L
      response.applicationDetails.head.applicationNumber shouldBe Some("GB123456789")
      response.applicationDetails.head.periodStartDate   shouldBe Some(periodStart)
      response.applicationDetails.head.ibanCode          shouldBe Some("encrypted-iban")
      response.applicationDetails.head.updateSeqNumber   shouldBe Some(3)
      response.applicationDetails.head.applicationStatus shouldBe Some("D")
      response.applicationDetails.head.submissionStatus  shouldBe Some("P")

      response.importationDetails                                 should have size 1
      response.importationDetails.head.itemNumber               shouldBe Some(1)
      response.importationDetails.head.goodsDescriptionCategory shouldBe Some("1")
      response.importationDetails.head.hasSadReferenceNumber    shouldBe Some("true")
      response.importationDetails.head.issuingDate              shouldBe Some(issuingDate)
      response.importationDetails.head.supplierAddressLine1     shouldBe Some("1 High Street")
      response.importationDetails.head.taxableAmount            shouldBe Some(BigDecimal("100.00"))
      response.importationDetails.head.vatAmount                shouldBe None

      response.purchaseDetails.map(_.itemNumber)      shouldBe List(Some(2), Some(3))
      response.purchaseDetails.head.supplierVatNumber shouldBe Some("EE123456789")
      response.purchaseDetails.head.invoiceDate       shouldBe Some(invoiceDate)
      response.purchaseDetails.head.vatAmount         shouldBe Some(BigDecimal("20.00"))

      response.attachmentDetails                         should have size 1
      response.attachmentDetails.head.attachmentNumber shouldBe Some(1)
      response.attachmentDetails.head.fileName         shouldBe Some("invoice.pdf")
      response.attachmentDetails.head.fileSize         shouldBe Some(42)
      response.attachmentDetails.head.fileContent      shouldBe Some(Base64.getEncoder.encodeToString("test file content".getBytes))

      verify(mockConnection).prepareCall(
        "{call EUVAT_FILE_DATA.EU_VAT_RETRIEVAL.getApplicationForSubmission(?, ?, ?, ?, ?)}"
      )
      verify(mockCallableStatement).setLong("p_application_id", 133L)
      verify(mockCallableStatement).registerOutParameter("p_application_details", OracleTypes.CURSOR)
      verify(mockCallableStatement).registerOutParameter("p_importations", OracleTypes.CURSOR)
      verify(mockCallableStatement).registerOutParameter("p_purchase_details", OracleTypes.CURSOR)
      verify(mockCallableStatement).registerOutParameter("p_attachments", OracleTypes.CURSOR)
      verify(applicationCursor).close()
      verify(importCursor).close()
      verify(purchaseCursor).close()
      verify(attachmentCursor).close()
    }

    "map null numeric and text columns to None" in {
      val importCursor = mock(classOf[ResultSet])
      when(mockCallableStatement.getObject(anyString(), any[Class[ResultSet]]())).thenReturn(null)
      when(mockCallableStatement.getObject("p_importations", classOf[ResultSet])).thenReturn(importCursor)
      when(importCursor.next()).thenReturn(true, false)

      val response = repository.getApplicationForSubmission(133L).futureValue

      response.importationDetails shouldBe List(
        SubmissionImportationDetails(None, None, None, None, None, None, None, None, None, None, None, None, None, None, None, None, None)
      )
    }

    "return empty lists when the cursors have no rows" in {
      when(mockCallableStatement.getObject(anyString(), any[Class[ResultSet]]())).thenReturn(mockResultSet)
      when(mockResultSet.next()).thenReturn(false)

      repository.getApplicationForSubmission(133L).futureValue shouldBe
        GetApplicationForSubmissionResponse(List.empty, List.empty, List.empty, List.empty)
    }

    "return empty lists when the stored procedure returns null cursors" in {
      when(mockCallableStatement.getObject(anyString(), any[Class[ResultSet]]())).thenReturn(null)

      repository.getApplicationForSubmission(133L).futureValue shouldBe
        GetApplicationForSubmissionResponse(List.empty, List.empty, List.empty, List.empty)
    }

    "fail the future when the stored procedure throws an SQLException" in {
      when(mockCallableStatement.execute()).thenThrow(new SQLException("DB error"))

      val result = repository.getApplicationForSubmission(133L).failed.futureValue

      result            shouldBe a[SQLException]
      result.getMessage shouldBe "DB error"
    }
  }

  "getSubmissionDateTime" should {
    "return the submission datetime from the stored procedure" in {
      val applicationId = 133L
      val submissionDate = LocalDateTime.of(2026, 11, 27, 13, 43)
      when(mockCallableStatement.getTimestamp("p_submission_datetime"))
        .thenReturn(java.sql.Timestamp.valueOf(submissionDate))

      val response = repository.getSubmissionDateTime(applicationId).futureValue

      response shouldBe SubmissionDateTimeResponse(submissionDate)
      verify(mockConnection).prepareCall(
        "{call EUVAT_FILE_DATA.EU_VAT_RETRIEVAL.getSubmissionDateTime(?, ?)}"
      )
      verify(mockCallableStatement).setLong("p_application_id", applicationId)
      verify(mockCallableStatement).registerOutParameter("p_submission_datetime", OracleTypes.DATE)
      verify(mockCallableStatement).execute()
    }
  }

  "updateApplicationVersion" should {
    "return the updated version and sequence number from the stored procedure" in {
      val request = UpdateApplicationVersionRequest(applicationId = 133L, updateSequenceNumber = 30)
      val applicationVersion = LocalDateTime.of(2026, 11, 27, 13, 43)
      when(mockCallableStatement.getTimestamp("p_application_version"))
        .thenReturn(java.sql.Timestamp.valueOf(applicationVersion))
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(31)

      val response = repository.updateApplicationVersion(request).futureValue

      response shouldBe UpdateApplicationVersionResponse(applicationVersion, 31)
      verify(mockConnection).prepareCall(
        "{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updateApplicationVersion(?, ?, ?)}"
      )
      verify(mockCallableStatement).setLong("p_application_id", 133L)
      verify(mockCallableStatement).setInt("p_update_seq_number", 30)
      verify(mockCallableStatement).registerOutParameter("p_update_seq_number", java.sql.Types.INTEGER)
      verify(mockCallableStatement).registerOutParameter("p_application_version", OracleTypes.DATE)
      verify(mockCallableStatement).execute()
    }

    "propagate stored procedure failures" in {
      when(mockCallableStatement.execute()).thenThrow(new SQLException("Lost update"))

      val exception = repository.updateApplicationVersion(UpdateApplicationVersionRequest(133L, 30)).failed.futureValue

      exception.getMessage shouldBe "Lost update"
    }
  }

  "updateSubmissionSuccess" should {

    val request = UpdateSubmissionSuccessRequest(
      applicationId        = 1L,
      applicationStatus    = "S",
      submitterId          = "na",
      submitterType        = "na",
      updateSequenceNumber = 2
    )

    "call the updateSubmissionSuccess stored procedure and return the update sequence number" in {
      when(mockCallableStatement.getInt("p_update_seq_number")).thenReturn(3)

      val response = repository.updateSubmissionSuccess(request).futureValue

      response shouldBe 3

      verify(mockConnection).prepareCall("{call EUVAT_FILE_DATA.EU_VAT_UPDATE.updateSubmissionSuccess(?, ?, ?, ?, ?)}")
      verify(mockCallableStatement).setLong("p_application_id", request.applicationId)
      verify(mockCallableStatement).setString("p_application_status", request.applicationStatus)
      verify(mockCallableStatement).setString("p_submitter_id", request.submitterId)
      verify(mockCallableStatement).setString("p_submitter_type", request.submitterType)
      verify(mockCallableStatement).setInt("p_update_seq_number", request.updateSequenceNumber)
      verify(mockCallableStatement).registerOutParameter("p_update_seq_number", OracleTypes.NUMBER)
      verify(mockCallableStatement).execute()
    }

    "propagate exception when stored procedure fails" in {
      when(mockCallableStatement.execute()).thenThrow(new java.sql.SQLException("SP failure"))

      val thrown = intercept[Exception](repository.updateSubmissionSuccess(request).futureValue)
      thrown.getMessage should include("SP failure")
    }
  }

  "getApplicationHeader" should {
    "return application Header from the stored procedure" in {
      val periodStart = LocalDateTime.of(2011, 6, 1, 0, 0)
      val periodEnd = LocalDateTime.of(2011, 10, 31, 23, 59, 59)
      val version = LocalDateTime.of(2009, 2, 1, 0, 0)

      val mockApplicationHeader: ApplicationHeader =
        ApplicationHeader(
          applicationId        = 133L,
          applicationNumber    = Some("GB123456789"),
          refundingCountryCode = Some("BG"),
          periodStartDate      = Some(periodStart),
          periodEndDate        = Some(periodEnd),
          applicationStatus    = Some("D"),
          applicationVersion   = Some(version),
          submissionStatus     = Some("S"),
          updateSequenceNumber = Some(32)
        )

      when(mockCallableStatement.getObject("p_application", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockResultSet.next()).thenReturn(true, false)
      when(mockResultSet.getLong("application_id")).thenReturn(133L)
      when(mockResultSet.getString("application_number")).thenReturn("GB123456789")
      when(mockResultSet.getString("refunding_country_code")).thenReturn("BG")
      when(mockResultSet.getTimestamp("period_start_date")).thenReturn(java.sql.Timestamp.valueOf(periodStart))
      when(mockResultSet.getTimestamp("period_end_date")).thenReturn(java.sql.Timestamp.valueOf(periodEnd))
      when(mockResultSet.getString("application_status")).thenReturn("D")
      when(mockResultSet.getTimestamp("application_version")).thenReturn(java.sql.Timestamp.valueOf(version))
      when(mockResultSet.getString("submission_status")).thenReturn("S")
      when(mockResultSet.getInt("update_seq_number")).thenReturn(32)

      val response = repository.getApplicationHeader(133L).futureValue

      response.applicationHeader                      shouldBe mockApplicationHeader
      response.applicationHeader.applicationId        shouldBe mockApplicationHeader.applicationId
      response.applicationHeader.applicationNumber    shouldBe mockApplicationHeader.applicationNumber
      response.applicationHeader.refundingCountryCode shouldBe mockApplicationHeader.refundingCountryCode
      response.applicationHeader.periodStartDate      shouldBe mockApplicationHeader.periodStartDate
      response.applicationHeader.periodEndDate        shouldBe mockApplicationHeader.periodEndDate
      response.applicationHeader.applicationStatus    shouldBe mockApplicationHeader.applicationStatus
      response.applicationHeader.applicationVersion   shouldBe mockApplicationHeader.applicationVersion
      response.applicationHeader.submissionStatus     shouldBe mockApplicationHeader.submissionStatus
      response.applicationHeader.updateSequenceNumber shouldBe mockApplicationHeader.updateSequenceNumber

      verify(mockConnection).prepareCall(
        "{call EUVAT_FILE_DATA.EU_VAT_RETRIEVAL.getApplicationHeader(?, ?)}"
      )
      verify(mockCallableStatement).setLong("p_application_id", 133L)
      verify(mockCallableStatement).registerOutParameter("p_application", OracleTypes.CURSOR)
      verify(mockResultSet).close()
    }

    "throw an exception when the cursor has no rows" in {
      when(mockCallableStatement.getObject("p_application", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockResultSet.next()).thenReturn(false)

      val exception = repository.getApplicationHeader(133L).failed.futureValue

      exception            shouldBe a[IllegalStateException]
      exception.getMessage shouldBe "Expected a ApplicationHeader but no record found"
    }

    "throw an exception when the application Header is not unique" in {
      when(mockCallableStatement.getObject("p_application", classOf[ResultSet])).thenReturn(mockResultSet)
      when(mockResultSet.next()).thenReturn(true, true)

      val exception = repository.getApplicationHeader(133L).failed.futureValue

      exception            shouldBe a[IllegalStateException]
      exception.getMessage shouldBe "Expected a ApplicationHeader be unique"
    }

    "throw an exception when no cursor for p_application" in {
      when(mockCallableStatement.getObject("p_application", classOf[ResultSet])).thenReturn(null)

      val exception = repository.getApplicationHeader(133L).failed.futureValue

      exception            shouldBe a[IllegalStateException]
      exception.getMessage shouldBe "Stored procedure returned no cursor for p_application"
    }

  }

}
